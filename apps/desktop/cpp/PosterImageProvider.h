#pragma once

#include <QObject>
#include <QPointer>
#include <QQuickAsyncImageProvider>
#include <QSize>
#include <QString>

#include <memory>

class PosterNetworkWorker;
struct PosterCache;

class PosterImageProvider : public QQuickAsyncImageProvider
{
public:
    PosterImageProvider();
    ~PosterImageProvider() override;

    QQuickImageResponse *requestImageResponse(const QString &id, const QSize &requestedSize) override;

private:
    std::shared_ptr<PosterCache> m_cache;
    QPointer<PosterNetworkWorker> m_worker;
};
