#pragma once

#include <QIcon>
#include <QObject>
#include <QPointer>

#include <optional>

class QEvent;
class QQuickWindow;

class DesktopWindowController : public QObject
{
    Q_OBJECT

public:
    DesktopWindowController(QQuickWindow *window, QObject *theme, QObject *parent = nullptr);

    static QIcon iconForTheme(bool darkMode);

public slots:
    void syncThemeIcon();
    void ensureNativeTaskbarStyle();
    void scheduleTaskbarStyleRefresh();

protected:
    bool eventFilter(QObject *watched, QEvent *event) override;

private:
    void applyThemeIcon(bool force);

    QPointer<QQuickWindow> m_window;
    QPointer<QObject> m_theme;
    std::optional<bool> m_appliedDarkMode;
    bool m_styleRefreshQueued = false;
};
