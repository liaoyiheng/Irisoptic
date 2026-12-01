#pragma once

#include <QByteArray>
#include <QHash>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QString>
#include <QTimer>
#include <QUrl>
#include <QVariantList>

#include <cstdint>
#include <map>
#include <memory>
#include <string>

class QNetworkAccessManager;
class QNetworkReply;
class QProcess;
class QTcpSocket;
class QTemporaryDir;

/// Persistent headless Edge/WebView2 CDP sniffer with image/CSS/ad blocking.
/// Lazily launches a single headless browser instance, communicates over pure
/// Qt QTcpSocket + RFC6455 WebSocket + CDP JSON, and resets the tab to
/// `about:blank` immediately upon capturing the first playable media stream.
class HeadlessSniffer : public QObject
{
    Q_OBJECT

public:
    explicit HeadlessSniffer(QObject *parent = nullptr);
    ~HeadlessSniffer() override;

    bool isRuntimeAvailable() const;
    void sniffUrl(const QString &pageUrl, const QVariantList &headers = {}, int timeoutMs = 10000);
    void cancel();

signals:
    void sniffCompleted(
        bool ok,
        const QString &mediaUrl,
        const QVariantList &headers,
        const QString &formatHint,
        const QString &error
    );

private:
    static QString locateBrowserExecutable();
    static quint16 pickFreeLocalPort();

    bool ensureBrowserStarted(QString &outError);
    void teardownBrowserProcess();
    void pollDevToolsTargets();
    void connectWebSocket(const QUrl &wsUrl);
    void resetSocketState();

    void onSocketConnected();
    void onSocketReadyRead();
    void onSocketClosedOrError(const QString &reason);
    void sendCdpCommand(const QString &method, const QJsonObject &params = {});

    void initializeCdpSession();
    void beginNavigation();
    void navigateBlank();
    void handleCdpMessage(const QByteArray &text);
    void evaluateCapturedUrl(const QString &url, std::map<std::string, std::string> headers);
    void finishSniff(
        bool ok,
        const QString &mediaUrl,
        const QVariantList &headers,
        const QString &formatHint,
        const QString &error
    );

    QProcess *m_process = nullptr;
    std::unique_ptr<QTemporaryDir> m_profileDir;
    QNetworkAccessManager *m_nam = nullptr;
    QPointer<QNetworkReply> m_discoveryReply;
    QTcpSocket *m_wsSocket = nullptr;

    QTimer m_discoveryTimer;
    QTimer m_timeoutTimer;

    quint16 m_debugPort = 0;
    int m_discoveryAttempts = 0;
    int m_nextCdpId = 1;

    bool m_wsConnecting = false;
    bool m_wsHandshakeDone = false;
    bool m_cdpInitialized = false;
    bool m_sniffActive = false;
    bool m_shuttingDown = false;

    QUrl m_wsUrl;
    QByteArray m_expectedAcceptKey;
    QByteArray m_rxBuffer;
    uint8_t m_fragOpcode = 0;
    QByteArray m_fragPayload;

    QString m_activeUrl;
    QString m_activeUserAgent;
    QVariantList m_activeHeaders;
    QHash<QString, std::map<std::string, std::string>> m_requestHeadersById;
};
