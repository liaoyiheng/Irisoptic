#pragma once

#include <QObject>
#include <QPointer>
#include <QQuickAsyncImageProvider>
#include <QSize>
#include <QString>
#include <QThreadPool>

#include <atomic>
#include <memory>

class PosterNetworkWorker;
class QThread;
struct PosterCache;
struct PosterInFlightState;

class PosterImageProvider : public QQuickAsyncImageProvider
{
public:
    PosterImageProvider();
    ~PosterImageProvider() override;

    QQuickImageResponse *requestImageResponse(const QString &id, const QSize &requestedSize) override;

private:
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<PosterInFlightState> m_inFlight;
    std::shared_ptr<std::atomic<bool>> m_shuttingDown;
    QString m_diskCacheDir;
    QThread *m_netThread = nullptr;
    QPointer<PosterNetworkWorker> m_worker;
    QThreadPool m_decodePool;
};
