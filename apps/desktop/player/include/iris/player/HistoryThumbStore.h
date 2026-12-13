#pragma once

#include <QSet>
#include <QString>

class QByteArray;

namespace iris::player {

struct HistoryThumbKey {
    QString configId;
    QString siteKey;
    QString itemId;
    QString lineKey;
    QString episodeKey;
    QString checkpointId;
};

class HistoryThumbStore {
public:
    explicit HistoryThumbStore(const QString& privateDirectory);

    static QString fileName(const HistoryThumbKey& key);
    QString pathFor(const QString& fileName) const;
    bool write(const QString& fileName, const QByteArray& pngData) const;
    bool remove(const QString& fileName) const;
    // Pass a complete reference snapshot. Unreferenced files younger than the grace
    // period can belong to captures that have not been committed to the database yet.
    int cleanupOrphans(const QSet<QString>& referenced, qint64 minimumAgeSeconds = 86400) const;

private:
    QString root_;
};

} // namespace iris::player
