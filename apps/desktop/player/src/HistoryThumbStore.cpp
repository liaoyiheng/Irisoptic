#include <iris/player/HistoryThumbStore.h>

#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QRegularExpression>
#include <QSaveFile>
#include <QtEndian>

namespace iris::player {
namespace {

bool samePath(const QString& left, const QString& right)
{
#ifdef Q_OS_WIN
    return left.compare(right, Qt::CaseInsensitive) == 0;
#else
    return left == right;
#endif
}

bool isManagedName(const QString& name, bool includeTemporary = false)
{
    static const QRegularExpression published(QStringLiteral("\\A[0-9a-f]{64}\\.png\\z"));
    static const QRegularExpression temporary(QStringLiteral("\\A[0-9a-f]{64}\\.png\\.[a-zA-Z0-9]{6}\\z"));
    return published.match(name).hasMatch() || (includeTemporary && temporary.match(name).hasMatch());
}

bool isSafeEntry(const QFileInfo& info)
{
    if (info.isSymLink() || info.isJunction())
        return false;
    return !info.exists() || (info.isFile() && samePath(info.canonicalFilePath(), info.absoluteFilePath()));
}

} // namespace

HistoryThumbStore::HistoryThumbStore(const QString& privateDirectory)
{
    if (privateDirectory.isEmpty())
        return;
    const QString absolute = QDir::cleanPath(QDir(privateDirectory).absolutePath());
    if (!QFileInfo::exists(absolute)) {
        // Check the nearest existing ancestor before creating any directories.
        QFileInfo parent(absolute);
        while (!parent.exists() && !parent.isRoot())
            parent.setFile(parent.absolutePath());
        if (!samePath(parent.canonicalFilePath(), parent.absoluteFilePath()) || !QDir().mkpath(absolute))
            return;
    }
    const QFileInfo dir(absolute);
    if (dir.isDir() && !dir.isRoot() && !dir.isSymLink() && !dir.isJunction()
        && samePath(dir.canonicalFilePath(), absolute))
        root_ = dir.canonicalFilePath();
}

QString HistoryThumbStore::fileName(const HistoryThumbKey& key)
{
    QCryptographicHash hash(QCryptographicHash::Sha256);
    for (const QString& part : {key.configId, key.siteKey, key.itemId, key.lineKey, key.episodeKey,
                                key.checkpointId}) {
        const QByteArray bytes = part.toUtf8();
        const auto length = qToBigEndian<quint64>(bytes.size());
        hash.addData(QByteArrayView(reinterpret_cast<const char*>(&length), sizeof(length)));
        hash.addData(bytes);
    }
    return QString::fromLatin1(hash.result().toHex()) + QStringLiteral(".png");
}

QString HistoryThumbStore::pathFor(const QString& fileName) const
{
    if (root_.isEmpty() || !isManagedName(fileName))
        return {};
    const QFileInfo root(root_);
    if (!samePath(root.canonicalFilePath(), root_) || root.isSymLink() || root.isJunction())
        return {};
    const QFileInfo target(QDir(root_).filePath(fileName));
    return isSafeEntry(target) ? target.absoluteFilePath() : QString();
}

bool HistoryThumbStore::write(const QString& fileName, const QByteArray& pngData) const
{
    const QString path = pathFor(fileName);
    if (path.isEmpty() || pngData.isEmpty())
        return false;
    QSaveFile file(path);
    return file.open(QIODevice::WriteOnly) && file.write(pngData) == pngData.size() && file.commit();
}

bool HistoryThumbStore::remove(const QString& fileName) const
{
    const QString path = pathFor(fileName);
    return !path.isEmpty() && (!QFileInfo::exists(path) || QFile::remove(path));
}

int HistoryThumbStore::cleanupOrphans(const QSet<QString>& referenced, qint64 minimumAgeSeconds) const
{
    const QFileInfo root(root_);
    if (root_.isEmpty() || !root.isDir() || root.isSymLink() || root.isJunction()
        || !samePath(root.canonicalFilePath(), root_))
        return 0;
    const auto cutoff = QDateTime::currentDateTimeUtc().addSecs(-qMax<qint64>(0, minimumAgeSeconds));
    int removed = 0;
    for (const QFileInfo& entry : QDir(root_).entryInfoList(QDir::Files | QDir::Hidden | QDir::NoSymLinks)) {
        if (isManagedName(entry.fileName(), true) && !referenced.contains(entry.fileName())
            && isSafeEntry(entry) && entry.lastModified() <= cutoff && QFile::remove(entry.absoluteFilePath()))
            ++removed;
    }
    return removed;
}

} // namespace iris::player
