@echo off
cd /d "%~dp0"
set CSC=C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe
if not exist "%CSC%" set CSC=C:\Windows\Microsoft.NET\Framework\v4.0.30319\csc.exe
if not exist "%CSC%" (
    echo .NET Framework 4.x csc.exe not found.
    pause
    exit /b 1
)
"%CSC%" /nologo /target:winexe /optimize+ /utf8output /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Web.Extensions.dll /out:PocketHubInput.exe PocketHubInput.cs
if errorlevel 1 (
    echo Compile failed!
    pause
    exit /b 1
)
start "" "%~dp0PocketHubInput.exe"
