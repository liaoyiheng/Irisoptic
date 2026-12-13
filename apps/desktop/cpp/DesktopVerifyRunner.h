#pragma once

#include <QString>

class QGuiApplication;
class QQuickWindow;

namespace iris::desktop {
void runDesktopVerification(QGuiApplication& app, QQuickWindow& window, const QString& outDir,
                            bool preview, bool verifyLiveStream);
int desktopVerifyFailure(const QString& reason);
}
