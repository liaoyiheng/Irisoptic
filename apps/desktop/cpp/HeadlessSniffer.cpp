#include "HeadlessSniffer.h"
#include "CdpWebSocketCodec.h"
#include "WebSniffer.h"

#include <QDir>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QProcess>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTemporaryDir>
#include <QVariantMap>

#include <algorithm>

namespace {

constexpr int kMaxDiscoveryAttempts = 25;
constexpr int kDiscoveryIntervalMs = 120;
constexpr int kMaxCachedRequests = 256;
constexpr char kDefaultUa[] =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

bool isExistingFile(const QString &path) {
    if (path.isEmpty()) return false;
    const QFileInfo fi(path);
    return fi.exists() && fi.isFile();
}

} // namespace

HeadlessSniffer::HeadlessSniffer(QObject *parent)
    : QObject(parent)
    , m_nam(new QNetworkAccessManager(this))
    , m_wsSocket(new QTcpSocket(this)) {
    m_discoveryTimer.setSingleShot(true);
    connect(&m_discoveryTimer, &QTimer::timeout, this, &HeadlessSniffer::pollDevToolsTargets);

    m_timeoutTimer.setSingleShot(true);
    connect(&m_timeoutTimer, &QTimer::timeout, this, [this]() {
        if (!m_sniffActive) return;
        navigateBlank();
        finishSniff(false, {}, {}, {}, QStringLiteral("Headless sniff timed out"));
    });

    connect(m_wsSocket, &QTcpSocket::connected, this, &HeadlessSniffer::onSocketConnected);
    connect(m_wsSocket, &QTcpSocket::readyRead, this, &HeadlessSniffer::onSocketReadyRead);
    connect(m_wsSocket, &QTcpSocket::disconnected, this, [this]() {
        onSocketClosedOrError(QStringLiteral("CDP WebSocket disconnected"));
    });
    connect(m_wsSocket, &QTcpSocket::errorOccurred, this, [this](QAbstractSocket::SocketError) {
        onSocketClosedOrError(m_wsSocket->errorString());
    });
}

HeadlessSniffer::~HeadlessSniffer() {
    m_timeoutTimer.stop();
    m_sniffActive = false;
    m_requestHeadersById.clear();
    teardownBrowserProcess();
}

QString HeadlessSniffer::locateBrowserExecutable() {
    const QString pfX86 = qEnvironmentVariable("ProgramFiles(x86)", QStringLiteral("C:/Program Files (x86)"));
    const QString pf = qEnvironmentVariable("ProgramFiles", QStringLiteral("C:/Program Files"));
    const QString localApp = qEnvironmentVariable("LOCALAPPDATA");

    const QStringList edgePaths = {
        QDir(pfX86).filePath(QStringLiteral("Microsoft/Edge/Application/msedge.exe")),
        QDir(pf).filePath(QStringLiteral("Microsoft/Edge/Application/msedge.exe")),
        localApp.isEmpty() ? QString() : QDir(localApp).filePath(QStringLiteral("Microsoft/Edge/Application/msedge.exe")),
    };
    for (const QString &p : edgePaths) {
        if (isExistingFile(p)) return QDir::toNativeSeparators(p);
    }

    const iris::WebView2RuntimeInfo info = iris::WebSniffer::detectWebView2Runtime();
    if (!info.available) return {};

    const QString loc = QString::fromStdString(info.location);
    const QString ver = QString::fromStdString(info.version);
    QStringList wv2Paths;
    if (!loc.isEmpty()) {
        wv2Paths.append(QDir(loc).filePath(QStringLiteral("msedgewebview2.exe")));
        if (!ver.isEmpty()) wv2Paths.append(QDir(loc).filePath(ver + QStringLiteral("/msedgewebview2.exe")));
    }
    if (!ver.isEmpty()) {
        const QString rel = QStringLiteral("Microsoft/EdgeWebView/Application/%1/msedgewebview2.exe").arg(ver);
        wv2Paths.append(QDir(pfX86).filePath(rel));
        wv2Paths.append(QDir(pf).filePath(rel));
    }
    for (const QString &p : wv2Paths) {
        if (isExistingFile(p)) return QDir::toNativeSeparators(p);
    }
    return {};
}

quint16 HeadlessSniffer::pickFreeLocalPort() {
    QTcpServer probe;
    if (!probe.listen(QHostAddress::LocalHost, 0)) return 0;
    const quint16 port = probe.serverPort();
    probe.close();
    return port;
}

bool HeadlessSniffer::isRuntimeAvailable() const {
    return !locateBrowserExecutable().isEmpty();
}

void HeadlessSniffer::sniffUrl(const QString &pageUrl, const QVariantList &headers, int timeoutMs) {
    const QString trimmed = pageUrl.trimmed();
    const bool isHttp = trimmed.startsWith(QStringLiteral("http://"), Qt::CaseInsensitive) ||
                        trimmed.startsWith(QStringLiteral("https://"), Qt::CaseInsensitive);
    if (!isHttp) {
        emit sniffCompleted(false, {}, {}, {}, QStringLiteral("Invalid HTTP(S) page URL"));
        return;
    }

    m_timeoutTimer.stop();
    m_requestHeadersById.clear();
    m_activeUrl = trimmed;
    m_activeHeaders = headers;
    m_sniffActive = true;
    m_timeoutTimer.start(std::max(1, timeoutMs));

    if (m_wsHandshakeDone && m_cdpInitialized && m_wsSocket->state() == QAbstractSocket::ConnectedState) {
        beginNavigation();
        return;
    }
    if (m_wsConnecting || m_discoveryTimer.isActive() || m_discoveryReply) return;

    QString startError;
    if (!ensureBrowserStarted(startError)) {
        finishSniff(false, {}, {}, {}, startError);
        return;
    }
    m_discoveryAttempts = 0;
    m_discoveryTimer.start(kDiscoveryIntervalMs);
}

void HeadlessSniffer::cancel() {
    if (!m_sniffActive) return;
    m_timeoutTimer.stop();
    m_sniffActive = false;
    m_requestHeadersById.clear();
    navigateBlank();
}

bool HeadlessSniffer::ensureBrowserStarted(QString &outError) {
    if (m_process && m_process->state() != QProcess::NotRunning && m_debugPort != 0) return true;

    const QString exePath = locateBrowserExecutable();
    if (exePath.isEmpty()) {
        outError = QStringLiteral("Microsoft Edge or WebView2 runtime not found");
        return false;
    }
    const quint16 port = pickFreeLocalPort();
    if (port == 0) {
        outError = QStringLiteral("Failed to allocate local debugging port");
        return false;
    }
    auto profileDir = std::make_unique<QTemporaryDir>(QDir::tempPath() + QStringLiteral("/irisoptic-sniffer-XXXXXX"));
    if (!profileDir->isValid()) {
        outError = QStringLiteral("Failed to create temporary browser profile directory");
        return false;
    }
    profileDir->setAutoRemove(true);

    teardownBrowserProcess();
    m_profileDir = std::move(profileDir);
    m_debugPort = port;

    m_process = new QProcess(this);
    m_process->setProgram(exePath);
    m_process->setArguments({
        QStringLiteral("--headless=new"), QStringLiteral("--disable-gpu"), QStringLiteral("--mute-audio"),
        QStringLiteral("--no-first-run"), QStringLiteral("--no-default-browser-check"),
        QStringLiteral("--disable-extensions"), QStringLiteral("--disable-background-networking"),
        QStringLiteral("--autoplay-policy=no-user-gesture-required"),
        QStringLiteral("--remote-debugging-port=%1").arg(m_debugPort),
        QStringLiteral("--remote-allow-origins=*"),
        QStringLiteral("--user-data-dir=%1").arg(m_profileDir->path()),
        QStringLiteral("about:blank"),
    });
    connect(m_process, &QProcess::finished, this, [this](int, QProcess::ExitStatus) {
        if (m_shuttingDown) return;
        resetSocketState();
        m_debugPort = 0;
        finishSniff(false, {}, {}, {}, QStringLiteral("Headless browser exited unexpectedly"));
    });

    m_process->start();
    if (!m_process->waitForStarted(3000)) {
        outError = QStringLiteral("Failed to launch headless browser: %1").arg(m_process->errorString());
        teardownBrowserProcess();
        return false;
    }
    return true;
}

void HeadlessSniffer::teardownBrowserProcess() {
    m_shuttingDown = true;
    m_discoveryTimer.stop();
    if (m_discoveryReply) {
        m_discoveryReply->abort();
        m_discoveryReply->deleteLater();
        m_discoveryReply = nullptr;
    }
    if (m_wsHandshakeDone && m_wsSocket->state() == QAbstractSocket::ConnectedState) {
        sendCdpCommand(QStringLiteral("Browser.close"));
        m_wsSocket->flush();
    }
    resetSocketState();
    if (m_process) {
        m_process->disconnect(this);
        if (m_process->state() != QProcess::NotRunning && !m_process->waitForFinished(350)) {
            m_process->terminate();
            if (!m_process->waitForFinished(400)) {
                m_process->kill();
                m_process->waitForFinished(1000);
            }
        }
        m_process->deleteLater();
        m_process = nullptr;
    }
    m_debugPort = 0;
    m_profileDir.reset();
    m_shuttingDown = false;
}

void HeadlessSniffer::resetSocketState() {
    m_wsConnecting = false;
    m_wsHandshakeDone = false;
    m_cdpInitialized = false;
    m_expectedAcceptKey.clear();
    m_rxBuffer.clear();
    m_fragOpcode = 0;
    m_fragPayload.clear();
    if (m_wsSocket && m_wsSocket->state() != QAbstractSocket::UnconnectedState) m_wsSocket->abort();
}

void HeadlessSniffer::pollDevToolsTargets() {
    if (m_shuttingDown || m_debugPort == 0) return;
    if (!m_process || m_process->state() == QProcess::NotRunning) {
        finishSniff(false, {}, {}, {}, QStringLiteral("Headless browser is not running"));
        return;
    }
    ++m_discoveryAttempts;
    QNetworkRequest req(QUrl(QStringLiteral("http://127.0.0.1:%1/json/list").arg(m_debugPort)));
    req.setTransferTimeout(1500);
    QNetworkReply *reply = m_nam->get(req);
    m_discoveryReply = reply;

    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        if (m_discoveryReply == reply) m_discoveryReply = nullptr;
        const QByteArray body = reply->readAll();
        const bool ok = (reply->error() == QNetworkReply::NoError);
        reply->deleteLater();
        if (m_shuttingDown) return;

        const QUrl wsUrl = ok ? iris::cdp_ws::selectDevToolsTargetWsUrl(body) : QUrl();
        if (wsUrl.isValid()) {
            connectWebSocket(wsUrl);
            return;
        }
        if (m_discoveryAttempts < kMaxDiscoveryAttempts && m_process &&
            m_process->state() != QProcess::NotRunning) {
            m_discoveryTimer.start(kDiscoveryIntervalMs);
            return;
        }
        teardownBrowserProcess();
        finishSniff(false, {}, {}, {}, QStringLiteral("Timed out waiting for CDP DevTools target"));
    });
}

void HeadlessSniffer::connectWebSocket(const QUrl &wsUrl) {
    resetSocketState();
    m_wsUrl = wsUrl;
    m_wsConnecting = true;
    const QString host = wsUrl.host().isEmpty() ? QStringLiteral("127.0.0.1") : wsUrl.host();
    m_wsSocket->connectToHost(host, wsUrl.port(m_debugPort));
}

void HeadlessSniffer::onSocketConnected() {
    const auto hs = iris::cdp_ws::buildHandshake(m_wsUrl, m_debugPort);
    m_expectedAcceptKey = hs.expectedAcceptKey;
    m_wsSocket->write(hs.httpBytes);
}

void HeadlessSniffer::onSocketReadyRead() {
    m_rxBuffer.append(m_wsSocket->readAll());
    if (!m_wsHandshakeDone) {
        const auto status = iris::cdp_ws::consumeHandshake(m_rxBuffer, m_expectedAcceptKey);
        if (status == iris::cdp_ws::HandshakeStatus::Pending) return;
        if (status == iris::cdp_ws::HandshakeStatus::Rejected) {
            onSocketClosedOrError(QStringLiteral("CDP WebSocket handshake rejected"));
            return;
        }
        m_wsConnecting = false;
        m_wsHandshakeDone = true;
        initializeCdpSession();
    }

    const auto drain = iris::cdp_ws::drainFrames(
        m_rxBuffer, m_fragOpcode, m_fragPayload,
        [this](const QByteArray &text) { handleCdpMessage(text); },
        [this](const QByteArray &ping) {
            if (m_wsSocket && m_wsSocket->state() == QAbstractSocket::ConnectedState) {
                m_wsSocket->write(iris::cdp_ws::encodeClientFrame(0x0A, ping));
            }
        });
    if (drain == iris::cdp_ws::DrainStatus::CloseReceived) {
        m_wsSocket->close();
    } else if (drain == iris::cdp_ws::DrainStatus::FrameTooLarge) {
        onSocketClosedOrError(QStringLiteral("CDP WebSocket frame exceeded size limit"));
    }
}

void HeadlessSniffer::onSocketClosedOrError(const QString &reason) {
    if (m_shuttingDown) return;
    teardownBrowserProcess();
    finishSniff(false, {}, {}, {}, reason.isEmpty() ? QStringLiteral("CDP connection lost") : reason);
}

void HeadlessSniffer::sendCdpCommand(const QString &method, const QJsonObject &params) {
    if (!m_wsHandshakeDone || !m_wsSocket || m_wsSocket->state() != QAbstractSocket::ConnectedState) return;
    QJsonObject msg{{QStringLiteral("id"), m_nextCdpId++}, {QStringLiteral("method"), method}};
    if (!params.isEmpty()) msg.insert(QStringLiteral("params"), params);
    m_wsSocket->write(iris::cdp_ws::encodeClientFrame(0x01, QJsonDocument(msg).toJson(QJsonDocument::Compact)));
}

void HeadlessSniffer::initializeCdpSession() {
    sendCdpCommand(QStringLiteral("Network.enable"));
    sendCdpCommand(QStringLiteral("Page.enable"));
    sendCdpCommand(QStringLiteral("Network.setBlockedURLs"), {{QStringLiteral("urls"), iris::cdp_ws::blockedUrlPatterns()}});
    m_cdpInitialized = true;
    if (m_sniffActive) beginNavigation();
}

void HeadlessSniffer::beginNavigation() {
    QJsonObject extraHeaders;
    QString ua = QString::fromLatin1(kDefaultUa);
    for (const QVariant &entry : m_activeHeaders) {
        const QVariantMap map = entry.toMap();
        QString name = map.value(QStringLiteral("name")).toString().trimmed();
        if (name.isEmpty()) name = map.value(QStringLiteral("key")).toString().trimmed();
        const QString value = map.value(QStringLiteral("value")).toString().trimmed();
        if (name.isEmpty() || value.isEmpty()) continue;
        if (name.compare(QStringLiteral("User-Agent"), Qt::CaseInsensitive) == 0) ua = value;
        else extraHeaders.insert(name, value);
    }
    m_activeUserAgent = ua;
    sendCdpCommand(QStringLiteral("Network.setUserAgentOverride"), {{QStringLiteral("userAgent"), m_activeUserAgent}});
    sendCdpCommand(QStringLiteral("Network.setExtraHTTPHeaders"), {{QStringLiteral("headers"), extraHeaders}});
    sendCdpCommand(QStringLiteral("Page.navigate"), {{QStringLiteral("url"), m_activeUrl}});
}

void HeadlessSniffer::navigateBlank() {
    if (!m_wsHandshakeDone || !m_cdpInitialized) return;
    sendCdpCommand(QStringLiteral("Page.stopLoading"));
    sendCdpCommand(QStringLiteral("Page.navigate"), {{QStringLiteral("url"), QStringLiteral("about:blank")}});
}

void HeadlessSniffer::handleCdpMessage(const QByteArray &text) {
    if (!m_sniffActive) return;
    const QJsonDocument doc = QJsonDocument::fromJson(text);
    if (!doc.isObject()) return;
    const QJsonObject root = doc.object();
    const QString method = root.value(QStringLiteral("method")).toString();
    const QJsonObject params = root.value(QStringLiteral("params")).toObject();
    const QString requestId = params.value(QStringLiteral("requestId")).toString();

    if (method == QStringLiteral("Network.requestWillBeSent")) {
        const QJsonObject req = params.value(QStringLiteral("request")).toObject();
        const QString url = req.value(QStringLiteral("url")).toString().trimmed();
        if (url.isEmpty() || iris::WebSniffer::shouldBlockAssetUrl(url.toStdString())) return;
        auto headers = iris::cdp_ws::jsonHeadersToMap(req.value(QStringLiteral("headers")).toObject());
        if (!requestId.isEmpty()) {
            if (m_requestHeadersById.size() >= kMaxCachedRequests) m_requestHeadersById.clear();
            m_requestHeadersById.insert(requestId, headers);
        }
        evaluateCapturedUrl(url, std::move(headers));
    } else if (method == QStringLiteral("Network.responseReceived")) {
        const QJsonObject resp = params.value(QStringLiteral("response")).toObject();
        const QString url = resp.value(QStringLiteral("url")).toString().trimmed();
        if (url.isEmpty() || iris::WebSniffer::shouldBlockAssetUrl(url.toStdString())) return;
        auto headers = m_requestHeadersById.take(requestId);
        QString mime = resp.value(QStringLiteral("mimeType")).toString().trimmed();
        if (mime.isEmpty()) mime = iris::cdp_ws::findHeaderIgnoreCase(resp.value(QStringLiteral("headers")).toObject(), QStringLiteral("content-type"));
        if (!mime.isEmpty()) headers["Content-Type"] = mime.toStdString();
        evaluateCapturedUrl(url, std::move(headers));
    }
}

void HeadlessSniffer::evaluateCapturedUrl(const QString &url, std::map<std::string, std::string> headers) {
    if (!iris::cdp_ws::hasHeaderIgnoreCase(headers, QStringLiteral("User-Agent")) && !m_activeUserAgent.isEmpty()) {
        headers["User-Agent"] = m_activeUserAgent.toStdString();
    }
    if (!iris::cdp_ws::hasHeaderIgnoreCase(headers, QStringLiteral("Referer")) && !m_activeUrl.isEmpty()) {
        headers["Referer"] = m_activeUrl.toStdString();
    }
    const auto candidate = iris::WebSniffer::matchRequest(url.toStdString(), headers);
    if (!candidate) return;

    QVariantList headerList;
    headerList.reserve(static_cast<qsizetype>(candidate->headers.size()));
    for (const auto &[k, v] : candidate->headers) {
        headerList.append(QVariantMap{{QStringLiteral("name"), QString::fromStdString(k)},
                                      {QStringLiteral("value"), QString::fromStdString(v)}});
    }
    navigateBlank();
    finishSniff(true, QString::fromStdString(candidate->url), headerList,
                QString::fromStdString(candidate->formatHint), QString());
}

void HeadlessSniffer::finishSniff(
    bool ok, const QString &mediaUrl, const QVariantList &headers,
    const QString &formatHint, const QString &error) {
    if (!m_sniffActive) return;
    m_timeoutTimer.stop();
    m_sniffActive = false;
    m_requestHeadersById.clear();
    emit sniffCompleted(ok, mediaUrl, headers, formatHint, error);
}
