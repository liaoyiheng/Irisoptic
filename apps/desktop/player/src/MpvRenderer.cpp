#include <iris/player/MpvRenderer.h>

#include "MpvCore.h"

#include <mpv/render_gl.h>

#include <QOpenGLContext>
#include <QOpenGLFramebufferObject>
#include <QOpenGLFunctions>
#include <QQuickOpenGLUtils>

namespace iris::player {
namespace {

void* getProcAddress(void* userdata, const char* name)
{
    auto* context = static_cast<QOpenGLContext*>(userdata);
    return reinterpret_cast<void*>(context->getProcAddress(QByteArray(name)));
}

} // namespace

MpvRenderer::~MpvRenderer()
{
    freeContext();
}

void MpvRenderer::synchronize(QQuickFramebufferObject* item)
{
    requestedCore_ = static_cast<MpvVideoItem*>(item)->core_;
}

void MpvRenderer::createContext()
{
    contextCore_ = requestedCore_;
    if (!contextCore_ || contextCore_->load.audioOnly)
        return;

    auto* context = QOpenGLContext::currentContext();
    mpv_opengl_init_params init{&getProcAddress, context};
    char api[] = MPV_RENDER_API_TYPE_OPENGL;
    mpv_render_param params[] = {
        {MPV_RENDER_PARAM_API_TYPE, api},
        {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &init},
        {MPV_RENDER_PARAM_INVALID, nullptr}
    };
    const int status = context ? mpv_render_context_create(&context_, contextCore_->handle, params)
                               : MPV_ERROR_UNSUPPORTED;
    if (status >= 0)
        mpv_render_context_set_update_callback(context_, &MpvRenderer::requestUpdate, contextCore_.get());
    contextCore_->mailbox->post([generation = contextCore_->generation, status](MpvVideoItem& item) {
        item.onRendererReady(generation, status);
    });
}

void MpvRenderer::freeContext()
{
    if (context_) {
        mpv_render_context_set_update_callback(context_, nullptr, nullptr);
        mpv_render_context_free(context_);
        context_ = nullptr;
    }
    submittedFrame_ = false;
    contextCore_.reset();
}

void MpvRenderer::requestUpdate(void* data)
{
    auto& core = *static_cast<MpvCore*>(data);
    core.mailbox->post([](MpvVideoItem& item) { item.update(); });
}

void MpvRenderer::render()
{
    if (contextCore_ != requestedCore_) {
        freeContext();
        createContext();
    }

    const auto* target = framebufferObject();
    auto* gl = QOpenGLContext::currentContext()->functions();
    gl->glDisable(GL_SCISSOR_TEST);
    gl->glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    gl->glClearColor(0, 0, 0, 1);
    gl->glClear(GL_COLOR_BUFFER_BIT);
    if (!context_) {
        QQuickOpenGLUtils::resetOpenGLState();
        return;
    }

    const uint64_t flags = mpv_render_context_update(context_);
    mpv_opengl_fbo fbo{static_cast<int>(target->handle()), target->width(), target->height(), GL_RGBA8};
    // The Quick item samples the FBO as a texture with mirrorVertically disabled.
    int flipY = 0;
    int blockForTargetTime = 0;
    mpv_render_param params[] = {
        {MPV_RENDER_PARAM_OPENGL_FBO, &fbo},
        {MPV_RENDER_PARAM_FLIP_Y, &flipY},
        {MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &blockForTargetTime},
        {MPV_RENDER_PARAM_INVALID, nullptr}
    };
    const int status = mpv_render_context_render(context_, params);
    QQuickOpenGLUtils::resetOpenGLState();
    if (status >= 0 && (flags & MPV_RENDER_UPDATE_FRAME) && !submittedFrame_) {
        submittedFrame_ = true;
        contextCore_->mailbox->post([generation = contextCore_->generation](MpvVideoItem& item) {
            item.onRenderedFrame(generation);
        });
    }
}

} // namespace iris::player
