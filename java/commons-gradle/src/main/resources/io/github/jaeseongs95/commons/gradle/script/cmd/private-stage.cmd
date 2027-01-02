rem SPDX-License-Identifier: Apache-2.0
rem Copyright (C) 2027 Jaeseong Song
rem The private temporary folder of a script. call :make_stage makes it and sets @@P@@_STAGE, where the files go, and
rem @@P@@_OUTER, which call :remove_stage deletes with everything in it. A script whose :make_stage failed has nothing to
rem remove. Needs plain-path, delayed expansion off, @@P@@_ICACLS and @@P@@_WHOAMI, no variables RANDOM and CD of the
rem caller, and an empty @@P@@_OUTER at the start.

:make_stage
rem Nobody else can write in either parent (the Windows folder with administrator rights, the local data of the user
rem without them), so nobody can replace the outer folder. cmd.exe cannot make a folder together with its access list, so the
rem outer one has the rights of its parent for a moment; the files go into a folder that is made inside it once it is closed.
set "@@P@@_STAGE_ID=@@STAGE_NAME@@-%RANDOM%-%RANDOM%-%RANDOM%" & set "@@P@@_ACCESS="
set "@@P@@_CHK=%SystemRoot%"
call :check_path "Windows folder" || exit /b 1
set "@@P@@_OUTER=%SystemRoot%\%@@P@@_STAGE_ID%"
mkdir "%@@P@@_OUTER%" >nul 2>&1 && goto :protect_stage
set "@@P@@_OUTER="
if not defined LOCALAPPDATA (echo @@SCRIPT@@: LOCALAPPDATA is not set& exit /b 1)
if not "%LOCALAPPDATA:"=%"=="%LOCALAPPDATA:"=_%" (echo @@SCRIPT@@: LOCALAPPDATA has a quote& exit /b 1)
set "@@P@@_CHK=%LOCALAPPDATA%"
call :check_path "LOCALAPPDATA" || exit /b 1
set "@@P@@_OUTER=%LOCALAPPDATA%\%@@P@@_STAGE_ID%"
mkdir "%@@P@@_OUTER%" >nul 2>&1 || (set "@@P@@_OUTER=" & echo @@SCRIPT@@: could not create a staging directory& exit /b 1)
rem The SID is the second quoted text; the first, the name of the user, can have a comma.
for /f tokens^=3^ delims^=^" %%S in ('"%@@P@@_WHOAMI%" /user /fo csv /nh') do set @@P@@_ACCESS="*%%S:(OI)(CI)F"
if not defined @@P@@_ACCESS (rmdir "%@@P@@_OUTER%" & echo @@SCRIPT@@: cannot read current user SID& exit /b 1)
:protect_stage
"%@@P@@_ICACLS%" "%@@P@@_OUTER%" /inheritance:r /grant:r "*S-1-5-18:(OI)(CI)F" "*S-1-5-32-544:(OI)(CI)F" %@@P@@_ACCESS% >nul || (rmdir "%@@P@@_OUTER%" & echo @@SCRIPT@@: failed to protect the staging directory& exit /b 1)
set "@@P@@_STAGE=%@@P@@_OUTER%\files"
mkdir "%@@P@@_STAGE%" || (rmdir /s /q "%@@P@@_OUTER%" & exit /b 1)
set "@@P@@_CHK=%@@P@@_STAGE%"
call :check_path "staging directory" || (rmdir /s /q "%@@P@@_OUTER%" & exit /b 1)
exit /b 0

:remove_stage
if exist "%@@P@@_OUTER%" rmdir /s /q "%@@P@@_OUTER%" >nul 2>&1
exit /b 0
