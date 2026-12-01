#pragma once

#include <QByteArray>
#include <QCryptographicHash>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QList>
#include <QRandomGenerator>
#include <QString>
#include <QUrl>
#include <QtEndian>

#include <cstdint>
#include <cstring>
#include <map>
#include <string>

namespace iris::cdp_ws {

constexpr qint64 kMaxHandshakeBytes = 16 * 1024;
constexpr uint64_t kMaxPayloadBytes = 16ULL * 1024ULL * 1024ULL;
constexpr char kWsGuid[] = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

struct HandshakeRequest {
    QByteArray httpBytes;
    QByteArray expectedAcceptKey;
};

enum class HandshakeStatus {
    Pending,
    Accepted,
    Rejected,
};

enum class DrainStatus {
    Ok,
    CloseReceived,
    FrameTooLarge,
};

inline HandshakeRequest buildHandshake(const QUrl &wsUrl, quint16 defaultPort) {
    quint32 words[4];
    QRandomGenerator::global()->fillRange(words);
    const QByteArray wsKey = QByteArray(reinterpret_cast<const char *>(words), 16).toBase64();
    const QByteArray expectedAccept =
        QCryptographicHash::hash(wsKey + kWsGuid, QCryptographicHash::Sha1).toBase64();

    QString path = wsUrl.path().isEmpty() ? QStringLiteral("/") : wsUrl.path();
    if (wsUrl.hasQuery()) {
        path += QLatin1Char('?') + wsUrl.query(QUrl::FullyEncoded);
    }
    const QString host = QStringLiteral("%1:%2")
        .arg(wsUrl.host().isEmpty() ? QStringLiteral("127.0.0.1") : wsUrl.host())
        .arg(wsUrl.port(defaultPort));

    const QByteArray req =
        "GET " + path.toUtf8() + " HTTP/1.1\r\n"
        "Host: " + host.toUtf8() + "\r\n"
        "Upgrade: websocket\r\n"
        "Connection: Upgrade\r\n"
        "Sec-WebSocket-Key: " + wsKey + "\r\n"
        "Sec-WebSocket-Version: 13\r\n\r\n";
    return HandshakeRequest{req, expectedAccept};
}

inline HandshakeStatus consumeHandshake(QByteArray &rxBuffer, const QByteArray &expectedAcceptKey) {
    const qsizetype headerEnd = rxBuffer.indexOf("\r\n\r\n");
    if (headerEnd < 0) {
        return rxBuffer.size() > kMaxHandshakeBytes ? HandshakeStatus::Rejected : HandshakeStatus::Pending;
    }

    const QList<QByteArray> lines = rxBuffer.left(headerEnd).split('\n');
    rxBuffer.remove(0, headerEnd + 4);

    const bool statusOk = !lines.isEmpty() && lines.first().contains("101");
    bool acceptOk = false;
    for (qsizetype i = 1; i < lines.size(); ++i) {
        const QByteArray line = lines[i].trimmed();
        const qsizetype colon = line.indexOf(':');
        if (colon > 0 && line.left(colon).trimmed().toLower() == "sec-websocket-accept") {
            acceptOk = (line.mid(colon + 1).trimmed() == expectedAcceptKey);
            break;
        }
    }
    return (statusOk && acceptOk) ? HandshakeStatus::Accepted : HandshakeStatus::Rejected;
}

inline QByteArray encodeClientFrame(uint8_t opcode, const QByteArray &payload) {
    QByteArray frame;
    const uint64_t len = static_cast<uint64_t>(payload.size());
    frame.reserve(payload.size() + 14);
    frame.append(static_cast<char>(0x80 | (opcode & 0x0F)));

    if (len < 126) {
        frame.append(static_cast<char>(0x80 | static_cast<uint8_t>(len)));
    } else if (len <= 0xFFFF) {
        frame.append(static_cast<char>(0x80 | 126));
        char ext[2];
        qToBigEndian<quint16>(static_cast<quint16>(len), ext);
        frame.append(ext, 2);
    } else {
        frame.append(static_cast<char>(0x80 | 127));
        char ext[8];
        qToBigEndian<quint64>(len, ext);
        frame.append(ext, 8);
    }

    const quint32 maskWord = QRandomGenerator::global()->generate();
    uint8_t maskKey[4];
    std::memcpy(maskKey, &maskWord, 4);
    frame.append(reinterpret_cast<const char *>(maskKey), 4);
    for (qsizetype i = 0; i < payload.size(); ++i) {
        frame.append(static_cast<char>(static_cast<uint8_t>(payload[i]) ^ maskKey[i & 3]));
    }
    return frame;
}

template <typename OnTextFn, typename OnPingFn>
inline DrainStatus drainFrames(
    QByteArray &rxBuffer,
    uint8_t &fragOpcode,
    QByteArray &fragPayload,
    OnTextFn &&onText,
    OnPingFn &&onPing) {
    while (rxBuffer.size() >= 2) {
        const auto *raw = reinterpret_cast<const uint8_t *>(rxBuffer.constData());
        const bool fin = (raw[0] & 0x80) != 0;
        const uint8_t opcode = raw[0] & 0x0F;
        const bool masked = (raw[1] & 0x80) != 0;
        uint64_t payloadLen = raw[1] & 0x7F;
        qsizetype offset = 2;

        if (payloadLen == 126) {
            if (rxBuffer.size() < 4) return DrainStatus::Ok;
            payloadLen = qFromBigEndian<quint16>(raw + 2);
            offset = 4;
        } else if (payloadLen == 127) {
            if (rxBuffer.size() < 10) return DrainStatus::Ok;
            payloadLen = qFromBigEndian<quint64>(raw + 2);
            offset = 10;
        }
        if (payloadLen > kMaxPayloadBytes) {
            return DrainStatus::FrameTooLarge;
        }

        const qsizetype totalLen = offset + (masked ? 4 : 0) + static_cast<qsizetype>(payloadLen);
        if (rxBuffer.size() < totalLen) {
            return DrainStatus::Ok;
        }

        uint8_t maskKey[4] = {};
        if (masked) {
            std::memcpy(maskKey, raw + offset, 4);
            offset += 4;
        }
        QByteArray payload = rxBuffer.mid(offset, static_cast<qsizetype>(payloadLen));
        rxBuffer.remove(0, totalLen);
        if (masked) {
            for (qsizetype i = 0; i < payload.size(); ++i) {
                payload[i] ^= static_cast<char>(maskKey[i & 3]);
            }
        }

        if (opcode == 0x09) {
            onPing(payload);
            continue;
        }
        if (opcode == 0x0A) continue;
        if (opcode == 0x08) return DrainStatus::CloseReceived;

        if (opcode == 0x01 || opcode == 0x02) {
            fragOpcode = opcode;
            fragPayload = std::move(payload);
        } else if (opcode == 0x00 && fragOpcode != 0) {
            fragPayload.append(payload);
        } else {
            continue;
        }
        if (fin) {
            const uint8_t doneOp = fragOpcode;
            QByteArray doneData = std::move(fragPayload);
            fragOpcode = 0;
            fragPayload.clear();
            if (doneOp == 0x01) {
                onText(doneData);
            }
        }
    }
    return DrainStatus::Ok;
}

inline QJsonArray blockedUrlPatterns() {
    static const QStringList kPatterns = {
        QStringLiteral("*.png"), QStringLiteral("*.jpg"), QStringLiteral("*.jpeg"),
        QStringLiteral("*.gif"), QStringLiteral("*.webp"), QStringLiteral("*.svg"),
        QStringLiteral("*.ico"), QStringLiteral("*.bmp"), QStringLiteral("*.avif"),
        QStringLiteral("*.css"), QStringLiteral("*.woff"), QStringLiteral("*.woff2"),
        QStringLiteral("*.ttf"), QStringLiteral("*.otf"), QStringLiteral("*.eot"),
        QStringLiteral("*google-analytics*"), QStringLiteral("*googletagmanager*"),
        QStringLiteral("*doubleclick*"), QStringLiteral("*googlesyndication*"),
        QStringLiteral("*cnzz.com*"), QStringLiteral("*hm.baidu.com*"),
        QStringLiteral("*umeng.com*"), QStringLiteral("*51.la*"),
    };
    QJsonArray arr;
    for (const QString &p : kPatterns) arr.append(p);
    return arr;
}

inline QUrl selectDevToolsTargetWsUrl(const QByteArray &jsonBody) {
    const QJsonDocument doc = QJsonDocument::fromJson(jsonBody);
    if (!doc.isArray()) return {};
    QString fallback;
    for (const QJsonValue &val : doc.array()) {
        const QJsonObject obj = val.toObject();
        const QString ws = obj.value(QStringLiteral("webSocketDebuggerUrl")).toString();
        if (ws.isEmpty()) continue;
        if (obj.value(QStringLiteral("type")).toString() == QStringLiteral("page")) return QUrl(ws);
        if (fallback.isEmpty()) fallback = ws;
    }
    return fallback.isEmpty() ? QUrl() : QUrl(fallback);
}

inline std::map<std::string, std::string> jsonHeadersToMap(const QJsonObject &obj) {
    std::map<std::string, std::string> out;
    for (auto it = obj.constBegin(); it != obj.constEnd(); ++it) {
        const QString val = it.value().toString().trimmed();
        if (!it.key().isEmpty() && !val.isEmpty()) out[it.key().toStdString()] = val.toStdString();
    }
    return out;
}

inline bool hasHeaderIgnoreCase(const std::map<std::string, std::string> &headers, const QString &target) {
    for (const auto &[k, v] : headers) {
        if (!v.empty() && QString::fromStdString(k).compare(target, Qt::CaseInsensitive) == 0) return true;
    }
    return false;
}

inline QString findHeaderIgnoreCase(const QJsonObject &obj, const QString &target) {
    for (auto it = obj.constBegin(); it != obj.constEnd(); ++it) {
        if (it.key().compare(target, Qt::CaseInsensitive) == 0) return it.value().toString().trimmed();
    }
    return {};
}

} // namespace iris::cdp_ws
