#pragma once

#include <QQuickRhiItem>
#include <QSize>

#include <memory>

#include <mpv/client.h>
#include <mpv/render.h>

struct ID3D11DeviceContext;
struct MpvUpdateGate;
class MpvVideoItem;
class QRhi;
class QRhiTexture;

class MpvRenderer : public QQuickRhiItemRenderer
{
public:
    explicit MpvRenderer(MpvVideoItem *item);
    ~MpvRenderer() override;

protected:
    void initialize(QRhiCommandBuffer *cb) override;
    void synchronize(QQuickRhiItem *item) override;
    void render(QRhiCommandBuffer *cb) override;

private:
    enum class Backend {
        None,
        D3D11,
        OpenGL
    };

    static void *getProcAddress(void *ctx, const char *name);
    static void onMpvRenderUpdate(void *ctx);

    void destroyRenderContext();
    void syncStatusToItem();
    void renderD3D11(QRhiCommandBuffer *cb, QRhiRenderTarget *rt, QRhiTexture *tex);
    void renderOpenGL(QRhiCommandBuffer *cb, QRhiRenderTarget *rt);

    std::shared_ptr<mpv_handle> m_mpv;
    std::shared_ptr<MpvUpdateGate> m_updateGate;
    mpv_render_context *m_mpvRender = nullptr;
    QRhi *m_rhi = nullptr;
    ID3D11DeviceContext *m_d3dContext = nullptr;
    Backend m_backend = Backend::None;
    QSize m_targetSize;
    QRhiTexture *m_lastColorTexture = nullptr;
    bool m_sizeChanged = false;
    bool m_hasRenderedOnce = false;
};
