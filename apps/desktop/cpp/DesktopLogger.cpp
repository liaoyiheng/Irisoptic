#include "DesktopLogger.h"

#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QLoggingCategory>
#include <QMutex>
#include <QRegularExpression>
#include <cstdio>

namespace iris::desktop {
namespace {
constexpr qint64 logSizeLimit = 2 * 1024 * 1024;
constexpr qsizetype recentWarningLimit = 50;
struct LogState {
    QMutex mutex;
    QFile file;
    bool stderrEnabled = false;
    int warningCount = 0;
    QStringList warnings;
};
LogState& logState() {
    static LogState state;
    return state;
}

QString redact(QString text) {
    static const QRegularExpression query(R"rx((https?://[^\s<>"'?#]+)\?[^\s<>"'#]*)rx",
                                           QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression header(R"rx((\b(?:set-cookie|cookie|authorization)\s*:\s*|\bcookie\s*=\s*)[^\r\n]+)rx",
                                            QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression credential(
        R"rx((\b[\w-]*(?:cookie|sessdata|token|authorization|password|secret)[\w-]*["']?\s*[:=]\s*)(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|(?:(?:bearer|basic)\s+)?[^\s,;&}\]]+))rx",
        QRegularExpression::CaseInsensitiveOption);
    text.replace(query, QStringLiteral("\\1"));
    text.replace(credential, QStringLiteral("\\1[redacted]"));
    return text.replace(header, QStringLiteral("\\1[redacted]")).trimmed();
}

bool countsAsWarning(const QMessageLogContext& context, const QString& message) {
    const auto category = QByteArrayView(context.category);
    if (category == "qt.qpa" || category.startsWith("qt.qpa.") || message.startsWith("[mpv:"))
        return false;
    return !message.startsWith("QWindowsWindow::setGeometry: Unable to set geometry") &&
           !message.startsWith("QStandardPaths: XDG_RUNTIME_DIR not set");
}

void logMessage(QtMsgType type, const QMessageLogContext& context, const QString& message) {
    const bool warning = type == QtWarningMsg || type == QtCriticalMsg || type == QtFatalMsg;
    const auto safe = redact(message);
    const auto line = (QDateTime::currentDateTimeUtc().toString(Qt::ISODateWithMs) + ' ' +
                       qFormatLogMessage(type, context, safe) + '\n').toUtf8();
    auto& state = logState();
    QMutexLocker lock(&state.mutex);
    if (warning && countsAsWarning(context, safe)) {
        ++state.warningCount;
        if (state.warnings.size() == recentWarningLimit)
            state.warnings.removeFirst();
        state.warnings.append(safe);
    }
    // The write position includes buffered bytes. QFile::size() can flush them.
    if (state.file.isOpen() && state.file.pos() >= logSizeLimit) {
        const auto path = state.file.fileName();
        const auto backup = path + QStringLiteral(".1");
        state.file.close();
        QFile::remove(backup);
        QFile::rename(path, backup);
        state.file.open(QIODevice::WriteOnly | QIODevice::Append | QIODevice::Text);
    }
    if (state.file.isOpen()) {
        state.file.write(line);
        if (warning)
            state.file.flush();
    }
    if (state.stderrEnabled) {
        std::fwrite(line.constData(), 1, line.size(), stderr);
        std::fflush(stderr);
    }
}
}

void installDesktopLogger(const QString& logDir) {
    auto& state = logState();
    {
        QMutexLocker lock(&state.mutex);
        state.stderrEnabled = qEnvironmentVariable("IRIS_LOG_STDERR") == "1";
        QDir().mkpath(logDir);
        state.file.close();
        state.file.setFileName(QDir(logDir).filePath("desktop-ui.log"));
        const auto mode = state.file.size() > logSizeLimit ? QIODevice::Truncate : QIODevice::Append;
        state.file.open(QIODevice::WriteOnly | QIODevice::Text | mode);
    }
    qInstallMessageHandler(logMessage);
}

int desktopQmlWarningCount() {
    auto& state = logState();
    QMutexLocker lock(&state.mutex);
    return state.warningCount;
}

QStringList desktopRecentWarnings() {
    auto& state = logState();
    QMutexLocker lock(&state.mutex);
    return state.warnings;
}
}
