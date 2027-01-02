rem SPDX-License-Identifier: Apache-2.0
rem Copyright (C) 2027 Jaeseong Song
rem call :release_url "<address of the repository>" "<latest or vX.Y.Z>" sets @@P@@_URL to the folder of the files of that
rem release, and call :fetch <name> <most bytes> downloads one of them. Needs delayed expansion off, @@P@@_CURL (curl.exe)
rem and a private folder @@P@@_STAGE (private-stage).

:release_url
if not exist "%@@P@@_CURL%" (echo @@SCRIPT@@: missing "%@@P@@_CURL%"& exit /b 1)
if "%~2"=="latest" (set "@@P@@_URL=%~1/releases/latest/download") else (set "@@P@@_URL=%~1/releases/download/%~2")
exit /b 0

:fetch
rem Downloads the file %~1 into the stage. A connection gets 15 seconds, as in the Java commands. %2 is the most bytes that the file
rem may have (0: any size).
rem No limit on the whole download: it fails only when less than 1 byte a second arrives for 60 seconds.
"%@@P@@_CURL%" -fsSL --proto =https --proto-redir =https --tlsv1.2 --max-redirs 5 --connect-timeout 15 --speed-limit 1 --speed-time 60 --max-filesize %2 "%@@P@@_URL%/%~1" -o "%@@P@@_STAGE%\%~1" || (echo @@SCRIPT@@: failed to download %~1& exit /b 1)
exit /b 0
