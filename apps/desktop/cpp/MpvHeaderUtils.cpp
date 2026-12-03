#include "MpvHeaderUtils.h"

#include <QSet>
#include <QVariantMap>

#include <algorithm>
#include <vector>

namespace MpvHeaderUtils {

namespace {

struct InlineTokenDef {
    const char *marker;
    const char *canonicalName;
};

constexpr InlineTokenDef kInlineHeaderTokens[] = {
    {"@referer=", "Referer"},
    {"@user-agent=", "User-Agent"},
    {"@cookie=", "Cookie"},
    {"@origin=", "Origin"},
    {"@authorization=", "Authorization"},
};

struct InlineTokenHit {
    qsizetype pos = 0;
    qsizetype valueStart = 0;
    QString canonicalName;
};

} // namespace

QString stripInlineHeaders(const QString &rawUrl, QList<QPair<QString, QString>> &extractedHeaders)
{
    QList<InlineTokenHit> hits;
    for (const auto &def : kInlineHeaderTokens) {
        const QString marker = QString::fromLatin1(def.marker);
        qsizetype searchFrom = 0;
        while (searchFrom < rawUrl.size()) {
            const qsizetype idx = rawUrl.indexOf(marker, searchFrom, Qt::CaseInsensitive);
            if (idx < 0) {
                break;
            }
            hits.append(InlineTokenHit{idx, idx + marker.size(), QString::fromLatin1(def.canonicalName)});
            searchFrom = idx + marker.size();
        }
    }
    if (hits.isEmpty()) {
        return rawUrl;
    }
    std::sort(hits.begin(), hits.end(), [](const InlineTokenHit &a, const InlineTokenHit &b) {
        return a.pos < b.pos;
    });

    const QString cleanUrl = rawUrl.left(hits.first().pos).trimmed();
    for (qsizetype i = 0; i < hits.size(); ++i) {
        const qsizetype endPos = (i + 1 < hits.size()) ? hits[i + 1].pos : rawUrl.size();
        const QString val = rawUrl.mid(hits[i].valueStart, endPos - hits[i].valueStart).trimmed();
        if (!val.isEmpty()) {
            extractedHeaders.append(qMakePair(hits[i].canonicalName, val));
        }
    }
    return cleanUrl;
}

QString sanitizeHeaderToken(const QString &raw)
{
    QString out = raw.trimmed();
    out.remove(QLatin1Char('\r'));
    out.remove(QLatin1Char('\n'));
    return out;
}

void setHttpHeaderFieldsArray(mpv_handle *mpv, const QList<QByteArray> &fields)
{
    std::vector<mpv_node> nodes;
    nodes.reserve(static_cast<size_t>(fields.size()));
    for (const QByteArray &field : fields) {
        mpv_node item{};
        item.format = MPV_FORMAT_STRING;
        item.u.string = const_cast<char *>(field.constData());
        nodes.push_back(item);
    }

    mpv_node_list list{};
    list.num = static_cast<int>(nodes.size());
    list.values = nodes.empty() ? nullptr : nodes.data();
    list.keys = nullptr;

    mpv_node arrayNode{};
    arrayNode.format = MPV_FORMAT_NODE_ARRAY;
    arrayNode.u.list = &list;

    mpv_set_property(mpv, "http-header-fields", MPV_FORMAT_NODE, &arrayNode);
}

void parseRequestHeaders(
    const QVariantList &headers,
    QString &outUserAgent,
    QList<QByteArray> &outHeaderFields)
{
    QSet<QString> seenNames;
    auto appendHeader = [&](const QString &rawName, const QString &rawValue) {
        const QString name = sanitizeHeaderToken(rawName);
        const QString value = sanitizeHeaderToken(rawValue);
        if (name.isEmpty() || value.isEmpty()) {
            return;
        }
        const QString lower = name.toLower();
        if (seenNames.contains(lower)) {
            return;
        }
        seenNames.insert(lower);
        if (lower == QStringLiteral("user-agent")) {
            outUserAgent = value;
        } else {
            outHeaderFields.append(QStringLiteral("%1: %2").arg(name, value).toUtf8());
        }
    };

    for (const QVariant &entry : headers) {
        if (entry.typeId() == QMetaType::QString) {
            const QString line = entry.toString();
            const qsizetype colon = line.indexOf(QLatin1Char(':'));
            if (colon > 0) {
                appendHeader(line.left(colon), line.mid(colon + 1));
            }
            continue;
        }
        const QVariantMap map = entry.toMap();
        if (map.isEmpty()) {
            continue;
        }
        QString name = map.value(QStringLiteral("name")).toString();
        if (name.isEmpty()) {
            name = map.value(QStringLiteral("key")).toString();
        }
        appendHeader(name, map.value(QStringLiteral("value")).toString());
    }
}

} // namespace MpvHeaderUtils
