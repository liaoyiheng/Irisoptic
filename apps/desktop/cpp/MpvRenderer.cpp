#include "MpvRenderer.h"
#include "MpvVideoItem.h"

#include <QMetaObject>
#include <QOpenGLContext>
#include <QOpenGLFramebufferObject>
#include <QQuickOpenGLUtils>

MpvRenderer::MpvRenderer(MpvVideoItem *item)
    : m_mpv(item->mpvHandle())
    , m_cbCtx{item, item->aliveToken()}
{
}

MpvRenderer::~MpvRenderer()
{
    if (m_mpvGl) {
        mpv_render_context_set_update_callback(m_mpvGl, nullptr, nullptr);
        mpv_render_context_free(m_mpvGl);
        m_mpvGl = nullptr;
    }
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
    auto *cbCtx = static_cast<UpdateCallbackContext *>(ctx);
    if (!cbCtx || !cbCtx->alive || !cbCtx->alive->load(std::memory_order_acquire)) {
        return;
    }
    QMetaObject::invokeMethod(cbCtx->item, "doUpdate", Qt::QueuedConnection);
}

QOpenGLFramebufferObject *MpvRenderer::createFramebufferObject(const QSize &size)
{
    QOpenGLFramebufferObjectFormat format;
    format.setAttachment(QOpenGLFramebufferObject::CombinedDepthStencil);
    return new QOpenGLFramebufferObject(size, format);
}

void MpvRenderer::render()
{
    if (!m_mpv) {
        return;
    }

    if (!m_mpvGl) {
        mpv_opengl_init_params glInitParams{getProcAddress, nullptr};
        mpv_render_param params[] = {
            {MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_OPENGL)},
            {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &glInitParams},
            {MPV_RENDER_PARAM_INVALID, nullptr}
        };
        if (mpv_render_context_create(&m_mpvGl, m_mpv.get(), params) >= 0) {
            mpv_render_context_set_update_callback(m_mpvGl, onMpvRenderUpdate, &m_cbCtx);
        }
    }

    if (m_mpvGl) {
        QOpenGLFramebufferObject *fbo = framebufferObject();
        mpv_opengl_fbo mpfbo{
            static_cast<int>(fbo->handle()),
            fbo->width(),
            fbo->height(),
            0
        };
        int flipY = 0;
        mpv_render_param params[] = {
            {MPV_RENDER_PARAM_OPENGL_FBO, &mpfbo},
            {MPV_RENDER_PARAM_FLIP_Y, &flipY},
            {MPV_RENDER_PARAM_INVALID, nullptr}
        };
        mpv_render_context_render(m_mpvGl, params);
    }

    QQuickOpenGLUtils::resetOpenGLState();
}
