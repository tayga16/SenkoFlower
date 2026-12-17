@echo off
setlocal
if not defined JAVA_HOME if exist "%USERPROFILE%\.tools\jdk21\bin\java.exe" if exist "%USERPROFILE%\.tools\jdk21\lib\tzdb.dat" (
    for %%F in ("%USERPROFILE%\.tools\jdk21\lib\tzdb.dat") do if %%~zF GTR 0 set "JAVA_HOME=%USERPROFILE%\.tools\jdk21"
)
if not defined JAVA_HOME (
    for /d %%D in ("%USERPROFILE%\.tools\jdkfix\jdk-21*") do if exist "%%~fD\bin\javac.exe" set "JAVA_HOME=%%~fD"
)
call "%~dp0gradlew.bat" run
