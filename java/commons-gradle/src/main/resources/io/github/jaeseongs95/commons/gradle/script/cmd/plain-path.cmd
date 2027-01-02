rem SPDX-License-Identifier: Apache-2.0
rem Copyright (C) 2027 Jaeseong Song
rem call :check_path "<label>" checks the path @@P@@_CHK and every folder above it and sets @@P@@_KIND to its attributes.
rem Define @@P@@_ABSENT_OK to accept a part that does not exist (its kind is "absent"), and @@P@@_ABSOLUTE_ONLY to accept
rem only a path that starts with a drive. call :copy_plain "<name>" copies the file @@P@@_CHK to that name in @@P@@_STAGE.
rem Needs @@P@@_FINDSTR and delayed expansion off.

:copy_plain
rem Copies the file @@P@@_CHK to the name in the argument, inside the staging directory.
call :check_path "%~1" || exit /b 1
if /i "%@@P@@_KIND:~0,1%"=="d" (echo @@SCRIPT@@: "%~1" is not a regular file& exit /b 1)
copy /b /y "%@@P@@_CHK%" "%@@P@@_STAGE%\%~1" >nul || (echo @@SCRIPT@@: failed to copy "%~1"& exit /b 1)
exit /b 0

:check_path
rem Checks the path @@P@@_CHK, which the argument names in a message, and every folder above it; @@P@@_KIND gets its attributes.
call :check_value || (echo @@SCRIPT@@: "%~1" uses a refused path or character& exit /b 1)
if defined @@P@@_ABSOLUTE_ONLY if not "%@@P@@_NORM:~1,2%"==":/" (echo @@SCRIPT@@: "%~1" must be an absolute drive path& exit /b 1)
rem Goes down from the drive, so a link is found also when the path steps back from it with "..".
set "@@P@@_REST=%@@P@@_CHK:/=\%"
if "%@@P@@_REST:~0,1%"=="\" set "@@P@@_REST=%CD:~0,2%%@@P@@_REST%"
if not "%@@P@@_REST:~1,1%"==":" set "@@P@@_REST=%CD%\%@@P@@_REST%"
if not "%@@P@@_REST:~1,2%"==":\" (echo @@SCRIPT@@: "%~1" must resolve to a drive path& exit /b 1)
set "@@P@@_CUR=%@@P@@_REST:~0,3%" & set "@@P@@_REST=%@@P@@_REST:~3%"
:link_loop
set "@@P@@_KIND=" & for %%I in ("%@@P@@_CUR%") do set "@@P@@_KIND=%%~aI"
if not defined @@P@@_KIND if defined @@P@@_ABSENT_OK set "@@P@@_KIND=absent"
if not defined @@P@@_KIND (echo @@SCRIPT@@: "%~1" does not exist: "%@@P@@_CUR%"& exit /b 1)
if not "%@@P@@_KIND:l=%"=="%@@P@@_KIND%" (echo @@SCRIPT@@: "%~1" crosses a link or junction: "%@@P@@_CUR%"& exit /b 1)
set "@@P@@_STEP=" & for /f "eol=\ tokens=1* delims=\" %%A in ("%@@P@@_REST%") do (set "@@P@@_STEP=%%A" & set "@@P@@_REST=%%B")
if not defined @@P@@_STEP exit /b 0
if not "%@@P@@_CUR:~-1%"=="\" set "@@P@@_CUR=%@@P@@_CUR%\"
set "@@P@@_CUR=%@@P@@_CUR%%@@P@@_STEP%" & goto :link_loop

:check_value
rem Refuses special characters, a UNC path and a path relative to a drive; writes no file, as it runs before there is a stage.
if not defined @@P@@_CHK exit /b 1
if not "%@@P@@_CHK:"=%"=="%@@P@@_CHK:"=_%" exit /b 1
set @@P@@_CHK| "%@@P@@_FINDSTR%" /r "[&|<>^%%!*?;`']" >nul
if not "%ERRORLEVEL%"=="1" exit /b 1
set "@@P@@_NORM=%@@P@@_CHK:\=/%"
if "%@@P@@_NORM:~0,2%"=="//" exit /b 1
if "%@@P@@_NORM:~1,1%"==":" if not "%@@P@@_NORM:~2,1%"=="/" exit /b 1
exit /b 0
