Unicode true
!include "MUI2.nsh"

!ifndef APP_EXE
!error "APP_EXE is required"
!endif
!ifndef OUT_FILE
!error "OUT_FILE is required"
!endif
!ifndef APP_VERSION
!define APP_VERSION "0.1.0"
!endif
!ifndef APP_ICON
!error "APP_ICON is required"
!endif

Name "FluidU1 SSH Installer"
OutFile "${OUT_FILE}"
InstallDir "$LOCALAPPDATA\Programs\FluidU1 SSH Installer"
InstallDirRegKey HKCU "Software\FluidSSHInstaller" "InstallDir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
ShowInstDetails show
ShowUninstDetails show

!define MUI_ABORTWARNING
!define MUI_ICON "${APP_ICON}"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
!insertmacro MUI_LANGUAGE "Polish"

Section "FluidU1 SSH Installer" SecMain
  SetOutPath "$INSTDIR"
  File "/oname=FluidU1-SSH-Installer.exe" "${APP_EXE}"
  Delete "$INSTDIR\Fluid-SSH-Installer.exe"
  Delete "$SMPROGRAMS\Fluid SSH Installer\Fluid SSH Installer.lnk"
  Delete "$SMPROGRAMS\Fluid SSH Installer\Odinstaluj.lnk"
  RMDir "$SMPROGRAMS\Fluid SSH Installer"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\FluidU1 SSH Installer"
  CreateShortCut "$SMPROGRAMS\FluidU1 SSH Installer\FluidU1 SSH Installer.lnk" "$INSTDIR\FluidU1-SSH-Installer.exe"
  CreateShortCut "$SMPROGRAMS\FluidU1 SSH Installer\Odinstaluj.lnk" "$INSTDIR\Uninstall.exe"
  WriteRegStr HKCU "Software\FluidSSHInstaller" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "DisplayName" "FluidU1 SSH Installer"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "DisplayVersion" "${APP_VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "DisplayIcon" "$INSTDIR\FluidU1-SSH-Installer.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "Publisher" "FluidU1"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "UninstallString" '$"$INSTDIR\Uninstall.exe$"'
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "QuietUninstallString" '$"$INSTDIR\Uninstall.exe$" /S'
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$INSTDIR\FluidU1-SSH-Installer.exe"
  Delete "$INSTDIR\Uninstall.exe"
  Delete "$SMPROGRAMS\FluidU1 SSH Installer\FluidU1 SSH Installer.lnk"
  Delete "$SMPROGRAMS\FluidU1 SSH Installer\Odinstaluj.lnk"
  RMDir "$SMPROGRAMS\FluidU1 SSH Installer"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FluidSSHInstaller"
  DeleteRegKey HKCU "Software\FluidSSHInstaller"
SectionEnd
