#pragma once

#include <QQuickFramebufferObject>

#include <memory>

struct mpv_render_context;

namespace iris::player {

class MpvCore;

class MpvRenderer final : public QQuickFramebufferObject::Renderer {
public:
    ~MpvRenderer() override;
    void synchronize(QQuickFramebufferObject* item) override;
    void render() override;

private:
    void createContext();
    void freeContext();
    static void requestUpdate(void* data);

    std::shared_ptr<MpvCore> requestedCore_;
    std::shared_ptr<MpvCore> contextCore_;
    mpv_render_context* context_ = nullptr;
    bool submittedFrame_ = false;
};

} // namespace iris::player
