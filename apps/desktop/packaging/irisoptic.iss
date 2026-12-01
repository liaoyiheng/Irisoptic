#ifndef MyAppVersion
  #define MyAppVersion "0.1.0"
#endif
#ifndef MyAppNumericVersion
  #define MyAppNumericVersion "0.1.0.0"
#endif
#ifndef MyStageDir
  #define MyStageDir "..\build\stage"
#endif
#ifndef MyOutputDir
  #define MyOutputDir "..\..\..\dist"
#endif

[Setup]
; Permanent AppId - NEVER change across releases so Windows recognizes future installers as in-place upgrades
AppId={{8E3C9F1A-6B24-4D87-A512-3F90E4C7B821}
AppName=Irisoptic
AppVersion={#MyAppVersion}
AppVerName=Irisoptic {#MyAppVersion}
AppPublisher=Irisoptic
VersionInfoVersion={#MyAppNumericVersion}
VersionInfoProductName=Irisoptic
VersionInfoProductVersion={#MyAppNumericVersion}
VersionInfoProductTextVersion={#MyAppVersion}
VersionInfoDescription=Irisoptic Desktop Setup
DefaultDirName={autopf}\Irisoptic
DefaultGroupName=Irisoptic
UsePreviousAppDir=yes
DisableProgramGroupPage=no
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog commandline
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=yes
CloseApplicationsFilter=*.exe,*.dll
RestartApplications=yes
UninstallDisplayIcon={app}\irisoptic_desktop.exe
UninstallDisplayName=Irisoptic
WizardStyle=modern
Compression=lzma2/max
SolidCompression=yes
OutputDir={#MyOutputDir}
OutputBaseFilename=irisoptic-v{#MyAppVersion}-win-x64-setup

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
; Stage directory prepared by package-windows.ps1 includes:
; - irisoptic_desktop.exe
; - Qt runtime deployed by windeployqt
; - libmpv-2.dll and iris_desktop_bridge.dll
; - py-host (and optional jar-host runtime when built)
Source: "{#MyStageDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\Irisoptic\Irisoptic"; Filename: "{app}\irisoptic_desktop.exe"
Name: "{autoprograms}\Irisoptic\{cm:UninstallProgram,Irisoptic}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\Irisoptic"; Filename: "{app}\irisoptic_desktop.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\irisoptic_desktop.exe"; Description: "{cm:LaunchProgram,Irisoptic}"; Flags: nowait postinstall skipifsilent
