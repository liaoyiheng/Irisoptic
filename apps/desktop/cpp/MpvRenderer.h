#pragma once

#include <QQuickFramebufferObject>

#include <atomic>
#include <memory>

#include <mpv/client.h>
#include <mpv/render_gl.h>

class MpvVideoItem;

class MpvRenderer : public QQuickFramebufferObject::Renderer
{
public:
    explicit MpvRenderer(MpvVideoItem *item);
    ~MpvRenderer() override;

    QOpenGLFramebufferObject *createFramebufferObject(const QSize &size) override;
    void render() override;

private:
    struct UpdateCallbackContext {
        MpvVideoItem *item;
        std::shared_ptr<std::atomic<bool>> alive;
    };

    static void *getProcAddress(void *ctx, const char *name);
    static void onMpvRenderUpdate(void *ctx);

    std::shared_ptr<mpv_handle> m_mpv;
    mpv_render_context *m_mpvGl = nullptr;
    UpdateCallbackContext m_cbCtx;
};
