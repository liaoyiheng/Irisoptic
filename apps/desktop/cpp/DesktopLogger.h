#pragma once

#include <QStringList>

namespace iris::desktop {
void installDesktopLogger(const QString& logDir);
int desktopQmlWarningCount();
QStringList desktopRecentWarnings();
}
