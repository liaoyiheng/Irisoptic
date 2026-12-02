#include "MpvRenderer.h"
#include "MpvVideoItem.h"

#include <QColor>
#include <QDebug>
#include <QMetaObject>
#include <QOpenGLContext>
#include <QOpenGLFunctions>

#include <rhi/qrhi.h>
#include <rhi/qrhi_platform.h>

#ifdef Q_OS_WIN
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <d3d11.h>
#endif

#include <mpv/render_d3d11.h>
#include <mpv/render_gl.h>

MpvRenderer::MpvRenderer(MpvVideoItem *item)
    : m_mpv(item ? item->mpvHandle() : nullptr)
    , m_updateGate(item ? item->updateGate() : nullptr)
{
}

MpvRenderer::~MpvRenderer()
{
    destroyRenderContext();
    m_mpv.reset();
}

void MpvRenderer::destroyRenderContext()
{
    if (m_mpvRender) {
        mpv_render_context_set_update_callback(m_mpvRender, nullptr, nullptr);
        mpv_render_context_free(m_mpvRender);
        m_mpvRender = nullptr;
    }
    m_d3dContext = nullptr;
    m_backend = Backend::None;
    m_hasRenderedOnce = false;
    m_lastColorTexture = nullptr;
}

void *MpvRenderer::getProcAddress(void * /*ctx*/, const char *name)
{
    QOpenGLContext *glctx = QOpenGLContext::currentContext();
    if (!glctx) {
        return nullptr;
    }
    return reinterpret_cast<void *>(glctx->getProcAddress(QByteArray(name)));
}

void MpvRenderer::onMpvRenderUpdate(void *ctx)
{
    auto *gate = static_cast<MpvUpdateGate *>(ctx);
    if (!gate) {
        return;
    }
    std::lock_guard<std::mutex> lock(gate->mutex);
    if (!gate->item) {
        return;
    }
    if (!gate->updateQueued.exchange(true, std::memory_order_acq_rel)) {
        QMetaObject::invokeMethod(gate->item, "doUpdate", Qt::QueuedConnection);
    }
}

void MpvRenderer::syncStatusToItem()
{
    if (!m_updateGate) {
        return;
    }
    const QString backendName = (m_backend == Backend::D3D11)
        ? QStringLiteral("D3D11")
        : ((m_backend == Backend::OpenGL) ? QStringLiteral("OpenGL") : QStringLiteral("None"));
    std::lock_guard<std::mutex> lock(m_updateGate->mutex);
    if (m_updateGate->item) {
        m_updateGate->item->setRhiRenderStatus(m_mpvRender != nullptr, backendName);
    }
}

void MpvRenderer::initialize(QRhiCommandBuffer *cb)
{
    Q_UNUSED(cb);
    QRhi *currentRhi = rhi();
    if (!currentRhi || !m_mpv) {
        return;
    }

    if (m_rhi == currentRhi && m_mpvRender) {
        return;
    }

    destroyRenderContext();
    m_rhi = currentRhi;

#ifdef Q_OS_WIN
    if (currentRhi->backend() == QRhi::D3D11) {
        const auto *handles = static_cast<const QRhiD3D11NativeHandles *>(currentRhi->nativeHandles());
        if (!handles || !handles->dev || !handles->context) {
            qWarning() << "[MpvRenderer] QRhiD3D11NativeHandles unavailable";
            syncStatusToItem();
            return;
        }
        auto *d3dDevice = static_cast<ID3D11Device *>(handles->dev);
        m_d3dContext = static_cast<ID3D11DeviceContext *>(handles->context);

        mpv_d3d11_init_params d3d11Init{ d3dDevice };
        mpv_render_param params[] = {
            {MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_D3D11)},
            {MPV_RENDER_PARAM_D3D11_INIT_PARAMS, &d3d11Init},
            {MPV_RENDER_PARAM_INVALID, nullptr}
        };
        const int err = mpv_render_context_create(&m_mpvRender, m_mpv.get(), params);
        if (err >= 0 && m_mpvRender) {
            m_backend = Backend::D3D11;
            mpv_render_context_set_update_callback(m_mpvRender, onMpvRenderUpdate, m_updateGate.get());
            qInfo() << "[MpvRenderer] Initialized native D3D11 zero-copy render context";
        } else {
            m_d3dContext = nullptr;
            qWarning() << "[MpvRenderer] Failed to create D3D11 mpv_render_context:"
                       << mpv_error_string(err);
        }
        syncStatusToItem();
        return;
    }
#endif

    if (currentRhi->backend() == QRhi::OpenGLES2) {
        if (!QOpenGLContext::currentContext()) {
            currentRhi->makeThreadLocalNativeContextCurrent();
        }
        mpv_opengl_init_params glInitParams{getProcAddress, nullptr};
        mpv_render_param params[] = {
            {MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_OPENGL)},
            {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &glInitParams},
            {MPV_RENDER_PARAM_INVALID, nullptr}
        };
        const int err = mpv_render_context_create(&m_mpvRender, m_mpv.get(), params);
        if (err >= 0 && m_mpvRender) {
            m_backend = Backend::OpenGL;
            mpv_render_context_set_update_callback(m_mpvRender, onMpvRenderUpdate, m_updateGate.get());
            qInfo() << "[MpvRenderer] Initialized OpenGL fallback render context";
        } else {
            qWarning() << "[MpvRenderer] Failed to create OpenGL mpv_render_context:"
                       << mpv_error_string(err);
        }
        syncStatusToItem();
        return;
    }

    syncStatusToItem();
    qWarning() << "[MpvRenderer] Unsupported QRhi backend:" << currentRhi->backendName();
}

void MpvRenderer::synchronize(QQuickRhiItem *item)
{
    auto *videoItem = qobject_cast<MpvVideoItem *>(item);
    if (!videoItem) {
        return;
    }

    const QSize newSize = videoItem->effectiveColorBufferSize();
    if (newSize != m_targetSize) {
        m_targetSize = newSize;
        m_sizeChanged = true;
    }

    const QString backendName = (m_backend == Backend::D3D11)
        ? QStringLiteral("D3D11")
        : ((m_backend == Backend::OpenGL) ? QStringLiteral("OpenGL") : QStringLiteral("None"));
    videoItem->setRhiRenderStatus(m_mpvRender != nullptr, backendName);
}

void MpvRenderer::render(QRhiCommandBuffer *cb)
{
    if (!cb) {
        return;
    }

    QRhiRenderTarget *rt = renderTarget();
    QRhiTexture *tex = colorTexture();
    if (!rt) {
        return;
    }

    if (!m_mpvRender) {
        initialize(cb);
    }

    if (!m_mpvRender) {
        cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0});
        cb->endPass();
        return;
    }

    const uint64_t updateFlags = mpv_render_context_update(m_mpvRender);
    const bool hasNewFrame = (updateFlags & MPV_RENDER_UPDATE_FRAME) != 0;
    const bool targetChanged = m_sizeChanged || (tex != m_lastColorTexture);
    m_sizeChanged = false;

    if (!hasNewFrame && !targetChanged && m_hasRenderedOnce) {
        return;
    }

    if (m_backend == Backend::D3D11) {
        renderD3D11(cb, rt, tex);
    } else if (m_backend == Backend::OpenGL) {
        renderOpenGL(cb, rt);
    } else {
        cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0});
        cb->endPass();
    }
}

void MpvRenderer::renderD3D11(QRhiCommandBuffer *cb, QRhiRenderTarget *rt, QRhiTexture *tex)
{
#ifdef Q_OS_WIN
    auto *d3dTex = tex
        ? reinterpret_cast<ID3D11Texture2D *>(static_cast<quintptr>(tex->nativeTexture().object))
        : nullptr;
    if (!d3dTex || !m_d3dContext) {
        cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0});
        cb->endPass();
        return;
    }

    cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0}, nullptr, QRhiCommandBuffer::ExternalContent);
    cb->beginExternal();

    // Ensure GS/HS/DS stages are unbound as required by libmpv D3D11 render API.
    m_d3dContext->ClearState();

    mpv_d3d11_fbo d3d11Fbo{ d3dTex };
    int blockForTargetTime = 0;
    mpv_render_param params[] = {
        {MPV_RENDER_PARAM_D3D11_FBO, &d3d11Fbo},
        {MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &blockForTargetTime},
        {MPV_RENDER_PARAM_INVALID, nullptr}
    };
    mpv_render_context_render(m_mpvRender, params);

    cb->endExternal();
    cb->endPass();

    mpv_render_context_report_swap(m_mpvRender);
    m_hasRenderedOnce = true;
    m_lastColorTexture = tex;
#else
    Q_UNUSED(tex);
    cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0});
    cb->endPass();
#endif
}

void MpvRenderer::renderOpenGL(QRhiCommandBuffer *cb, QRhiRenderTarget *rt)
{
    cb->beginPass(rt, QColor(0, 0, 0, 255), {1.0f, 0}, nullptr, QRhiCommandBuffer::ExternalContent);
    cb->beginExternal();

    GLint fboId = 0;
    if (QOpenGLContext *glctx = QOpenGLContext::currentContext()) {
        if (QOpenGLFunctions *funcs = glctx->functions()) {
            funcs->glGetIntegerv(GL_FRAMEBUFFER_BINDING, &fboId);
        }
    }

    const QSize rtSize = rt->pixelSize();
    mpv_opengl_fbo mpfbo{
        static_cast<int>(fboId),
        rtSize.width(),
        rtSize.height(),
        0
    };
    int flipY = 0;
    int blockForTargetTime = 0;
    mpv_render_param params[] = {
        {MPV_RENDER_PARAM_OPENGL_FBO, &mpfbo},
        {MPV_RENDER_PARAM_FLIP_Y, &flipY},
        {MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &blockForTargetTime},
        {MPV_RENDER_PARAM_INVALID, nullptr}
    };
    mpv_render_context_render(m_mpvRender, params);

    cb->endExternal();
    cb->endPass();

    mpv_render_context_report_swap(m_mpvRender);
    m_hasRenderedOnce = true;
    m_lastColorTexture = colorTexture();
}
