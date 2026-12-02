#pragma once

#include "CoreBridge.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QProcess>
#include <QStandardPaths>
#include <QTimer>

#include <cstdint>

struct BridgeHandle;

extern "C" {
void iris_desktop_free_string(char *ptr);
}
