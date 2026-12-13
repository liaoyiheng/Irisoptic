#pragma once

#include <QtGlobal>

namespace iris::player {

class FirstFrameGate {
public:
    void reset(qulonglong requestId) { *this = FirstFrameGate(requestId); }

    void rendered(qulonglong requestId)
    {
        if (requestId == requestId_)
            rendered_ = true;
    }

    bool confirm(qulonglong requestId, bool running, bool hasVideoSize, bool audioPlaying)
    {
        if (requestId != requestId_ || confirmed_ || !running
            || !((rendered_ && hasVideoSize) || audioPlaying))
            return false;
        confirmed_ = true;
        return true;
    }

    bool confirmed() const { return confirmed_; }
    bool hasRendered() const { return rendered_; }
    FirstFrameGate() = default;

private:
    explicit FirstFrameGate(qulonglong requestId) : requestId_(requestId) {}
    qulonglong requestId_ = 0;
    bool rendered_ = false;
    bool confirmed_ = false;
};

} // namespace iris::player
