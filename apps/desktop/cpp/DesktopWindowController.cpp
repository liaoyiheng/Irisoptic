#include "DesktopWindowController.h"

#include <QEvent>
#include <QGuiApplication>
#include <QMetaObject>
#include <QPlatformSurfaceEvent>
#include <QQuickWindow>
#include <QTimer>
#include <QVariant>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#endif

DesktopWindowController::DesktopWindowController(QQuickWindow *window, QObject *theme, QObject *parent)
    : QObject(parent)
    , m_window(window)
    , m_theme(theme)
{
    if (m_window) {
        m_window->installEventFilter(this);
        connect(m_window, &QWindow::visibilityChanged, this, &DesktopWindowController::scheduleTaskbarStyleRefresh);
        if (m_window->metaObject()->indexOfSignal("pipModeChanged()") >= 0) {
            connect(m_window, SIGNAL(pipModeChanged()), this, SLOT(scheduleTaskbarStyleRefresh()));
        }
    }

    if (m_theme && m_theme->metaObject()->indexOfSignal("darkModeChanged()") >= 0) {
        connect(m_theme, SIGNAL(darkModeChanged()), this, SLOT(syncThemeIcon()));
    }

    applyThemeIcon(true);
    ensureNativeTaskbarStyle();
    scheduleTaskbarStyleRefresh();
}

QIcon DesktopWindowController::iconForTheme(bool darkMode)
{
    const QString icoPath = darkMode
        ? QStringLiteral(":/icons/app_icon_dark.ico")
        : QStringLiteral(":/icons/app_icon_light.ico");
    QIcon ico(icoPath);
    if (!ico.availableSizes().isEmpty()) {
        return ico;
    }

    const QString pngPath = darkMode
        ? QStringLiteral(":/icons/brand_icon_dark_256.png")
        : QStringLiteral(":/icons/brand_icon_light_256.png");
    return QIcon(pngPath);
}

void DesktopWindowController::syncThemeIcon()
{
    applyThemeIcon(false);
}

void DesktopWindowController::applyThemeIcon(bool force)
{
    const bool darkMode = m_theme ? m_theme->property("darkMode").toBool() : true;
    if (!force && m_appliedDarkMode.has_value() && *m_appliedDarkMode == darkMode) {
        return;
    }
    m_appliedDarkMode = darkMode;

    const QIcon icon = iconForTheme(darkMode);
    QGuiApplication::setWindowIcon(icon);
    if (m_window) {
        m_window->setIcon(icon);
    }
}

void DesktopWindowController::scheduleTaskbarStyleRefresh()
{
    if (m_styleRefreshQueued || !m_window) {
        return;
    }
    m_styleRefreshQueued = true;
    QTimer::singleShot(0, this, [this]() {
        m_styleRefreshQueued = false;
        ensureNativeTaskbarStyle();
    });
}

void DesktopWindowController::ensureNativeTaskbarStyle()
{
#ifdef Q_OS_WIN
    if (!m_window || !m_window->handle()) {
        return;
    }
    const WId wid = m_window->winId();
    if (!wid) {
        return;
    }
    HWND hwnd = reinterpret_cast<HWND>(static_cast<uintptr_t>(wid));
    if (!hwnd || !IsWindow(hwnd)) {
        return;
    }

    // Frameless Qt windows strip WS_MINIMIZEBOX / WS_SYSMENU on Windows, which
    // prevents taskbar icon clicks from minimizing/restoring the window.
    // Adding only these bits (without WS_CAPTION/WS_THICKFRAME) keeps the
    // frameless visuals intact while restoring full taskbar interaction.
    constexpr LONG_PTR kTaskbarStyleBits = WS_MINIMIZEBOX | WS_MAXIMIZEBOX | WS_SYSMENU;
    const LONG_PTR currentStyle = GetWindowLongPtrW(hwnd, GWL_STYLE);
    const LONG_PTR desiredStyle = currentStyle | kTaskbarStyleBits;
    if (desiredStyle != currentStyle) {
        SetWindowLongPtrW(hwnd, GWL_STYLE, desiredStyle);
        SetWindowPos(
            hwnd,
            nullptr,
            0,
            0,
            0,
            0,
            SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED
        );
    }
#endif
}

bool DesktopWindowController::eventFilter(QObject *watched, QEvent *event)
{
    if (watched == m_window && event) {
        switch (event->type()) {
        case QEvent::WinIdChange:
            scheduleTaskbarStyleRefresh();
            applyThemeIcon(true);
            break;
        case QEvent::PlatformSurface: {
            auto *surfaceEvent = static_cast<QPlatformSurfaceEvent *>(event);
            if (surfaceEvent->surfaceEventType() == QPlatformSurfaceEvent::SurfaceCreated) {
                scheduleTaskbarStyleRefresh();
                applyThemeIcon(true);
            }
            break;
        }
        case QEvent::Show:
        case QEvent::Expose:
        case QEvent::WindowActivate:
        case QEvent::WindowStateChange:
            ensureNativeTaskbarStyle();
            break;
        default:
            break;
        }
    }
    return QObject::eventFilter(watched, event);
}
