#pragma once

#include <QObject>
#include <QPointer>
#include <QQuickAsyncImageProvider>
#include <QSize>
#include <QString>

#include <memory>

class PosterNetworkWorker;
class QThread;
struct PosterCache;

class PosterImageProvider : public QQuickAsyncImageProvider
{
public:
    PosterImageProvider();
    ~PosterImageProvider() override;

    QQuickImageResponse *requestImageResponse(const QString &id, const QSize &requestedSize) override;

private:
    std::shared_ptr<PosterCache> m_cache;
    QString m_diskCacheDir;
    QThread *m_netThread = nullptr;
    QPointer<PosterNetworkWorker> m_worker;
};
