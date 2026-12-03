#pragma once

#include <QByteArray>
#include <QList>
#include <QPair>
#include <QString>
#include <QVariantList>

#include <mpv/client.h>

namespace MpvHeaderUtils {

QString stripInlineHeaders(const QString &rawUrl, QList<QPair<QString, QString>> &extractedHeaders);
QString sanitizeHeaderToken(const QString &raw);
void setHttpHeaderFieldsArray(mpv_handle *mpv, const QList<QByteArray> &fields);
void parseRequestHeaders(
    const QVariantList &headers,
    QString &outUserAgent,
    QList<QByteArray> &outHeaderFields);

} // namespace MpvHeaderUtils
