rem SPDX-License-Identifier: Apache-2.0
rem Copyright (C) 2027 Jaeseong Song
rem :check_repo and :check_tag take the value of @@P@@_CHK: an owner/name, a vX.Y.Z. Needs @@P@@_STAGE, a private folder,
rem and @@P@@_FINDSTR.

:check_repo
set @@P@@_CHK> "%@@P@@_STAGE%\value" || exit /b 1
"%@@P@@_FINDSTR%" /r /c:"\.\." /c:"=/" /c:"=\./" /c:"/$" /c:"/\.$" "%@@P@@_STAGE%\value" >nul
if not "%ERRORLEVEL%"=="1" exit /b 1
"%@@P@@_FINDSTR%" /r /x /c:"@@P@@_CHK=[abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_.-]*/[abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_.-]*" "%@@P@@_STAGE%\value" >nul || exit /b 1
for /f "tokens=1,2 delims=/" %%A in ("%@@P@@_CHK%") do (set "@@P@@_OWNER=%%A" & set "@@P@@_PROJECT=%%B")
if not "%@@P@@_OWNER:~100%%@@P@@_PROJECT:~100%"=="" exit /b 1
exit /b 0

:check_tag
rem A number has no leading zero and at most nine digits: one version has one text, and it fits the Java commands.
set @@P@@_CHK> "%@@P@@_STAGE%\value" || exit /b 1
"%@@P@@_FINDSTR%" /r /c:"[v.]0[0123456789]" /c:"[0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789]" "%@@P@@_STAGE%\value" >nul
if not "%ERRORLEVEL%"=="1" exit /b 1
"%@@P@@_FINDSTR%" /r /x /c:"@@P@@_CHK=v[0123456789][0123456789]*\.[0123456789][0123456789]*\.[0123456789][0123456789]*" "%@@P@@_STAGE%\value" >nul
exit /b %ERRORLEVEL%
