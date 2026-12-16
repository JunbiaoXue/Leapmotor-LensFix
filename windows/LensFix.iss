[Setup]
AppId=JunbiaoXue.LeapmotorLensFix
AppName=LensFix
AppVersion=1.1.0
AppPublisher=JunbiaoXue
AppPublisherURL=https://github.com/JunbiaoXue/Leapmotor-LensFix
DefaultDirName={localappdata}\Programs\LensFix
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir=..\dist
OutputBaseFilename=LensFix-1.1.0-Windows-x64-Setup
SetupIconFile=LensFix.ico
UninstallDisplayIcon={app}\LensFix.exe
WizardStyle=modern
Compression=lzma2/fast
SolidCompression=yes
CloseApplications=yes
RestartApplications=no

[Files]
Source: "..\dist\app\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{userprograms}\LensFix"; Filename: "{app}\LensFix.exe"
Name: "{userdesktop}\LensFix"; Filename: "{app}\LensFix.exe"

[Run]
Filename: "{app}\LensFix.exe"; Description: "Launch LensFix"; Flags: nowait postinstall skipifsilent
