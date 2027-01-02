rem SPDX-License-Identifier: Apache-2.0
rem Copyright (C) 2027 Jaeseong Song
rem Checks of a signed release in @@P@@_STAGE. Needs release-names, delayed expansion off, RELEASE_SIGNING_KEY (the line of
rem the public key), @@P@@_FINDSTR, @@P@@_CERTUTIL and @@P@@_SSHKEYGEN.
rem call :verify_sig_and_tag "<vX.Y.Z or latest>" checks the signature and the release and sets @@P@@_RESOLVED_TAG;
rem call :verify_staged_hash "<name>" then checks a file of @@P@@_STAGE. :compute_sha256 "<name>" sets @@P@@_ACTUAL.

:verify_sig_and_tag
if not exist "%@@P@@_SSHKEYGEN%" (echo @@SCRIPT@@: missing "%@@P@@_SSHKEYGEN%"; add OpenSSH Client optional feature& exit /b 1)
if not exist "%@@P@@_STAGE%\SHA256SUMS" (echo @@SCRIPT@@: SHA256SUMS is missing& exit /b 1)
if not exist "%@@P@@_STAGE%\SHA256SUMS.sig" (echo @@SCRIPT@@: SHA256SUMS.sig is missing; unsigned releases are refused& exit /b 1)
set "@@P@@_ALLOWED=%@@P@@_STAGE%\allowed_signers" & set "@@P@@_SIG_OUT=%@@P@@_STAGE%\ssh-keygen.out"
echo @@SIGNER@@ namespaces="@@SIGNER@@" %RELEASE_SIGNING_KEY%>"%@@P@@_ALLOWED%"
rem An exit code of ssh-keygen can be negative: every code but 0 is a failure.
"%@@P@@_SSHKEYGEN%" -Y verify -f "%@@P@@_ALLOWED%" -I @@SIGNER@@ -n @@SIGNER@@ -s "%@@P@@_STAGE%\SHA256SUMS.sig" < "%@@P@@_STAGE%\SHA256SUMS" > "%@@P@@_SIG_OUT%" 2>&1 || (type "%@@P@@_SIG_OUT%" >&2 & echo @@SCRIPT@@: invalid SHA256SUMS signature& exit /b 1)
call :read_manifest || exit /b 1
call :check_tag || (echo @@SCRIPT@@: invalid release tag in SHA256SUMS& exit /b 1)
set "@@P@@_RESOLVED_TAG=%@@P@@_CHK%"
if not "%~1"=="latest" if not "%@@P@@_RESOLVED_TAG%"=="%~1" (echo @@SCRIPT@@: signed SHA256SUMS belongs to %@@P@@_RESOLVED_TAG%, not %~1& exit /b 1)
exit /b 0

:read_manifest
rem A line is empty, a comment (any character, so it is taken out first), or the digest and the plain name of one file; no two
rem names differ only in case. The gaps in the brackets are a space and a tab. @@P@@_CHK gets the release of the first line.
set "@@P@@_CHK="
rem A carriage return inside a line would hide what follows it, also in a comment; "copy /z" writes one, which a variable of a
rem "for" keeps. At the end of a line nothing follows it.
for /f %%R in ('copy /z "%~f0" nul') do "%@@P@@_FINDSTR%" /r /c:"%%R." "%@@P@@_STAGE%\SHA256SUMS" >nul
if not "%ERRORLEVEL%"=="1" (echo @@SCRIPT@@: SHA256SUMS has a malformed line& exit /b 1)
"%@@P@@_FINDSTR%" /n "^" "%@@P@@_STAGE%\SHA256SUMS" > "%@@P@@_STAGE%\lines"
"%@@P@@_FINDSTR%" /b /c:"1:# @@SIGNER@@ v" "%@@P@@_STAGE%\lines" > "%@@P@@_STAGE%\first"
for /f "usebackq tokens=2*" %%A in ("%@@P@@_STAGE%\first") do set "@@P@@_CHK=%%B"
if not defined @@P@@_CHK (echo @@SCRIPT@@: signed SHA256SUMS first line is not '# @@SIGNER@@ vX.Y.Z'& exit /b 1)
"%@@P@@_FINDSTR%" /v /r /c:"^[ 	]*#" "%@@P@@_STAGE%\SHA256SUMS" > "%@@P@@_STAGE%\entries"
"%@@P@@_FINDSTR%" /r /c:"[^abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 	._*-]" /c:"[^ 	]\*" "%@@P@@_STAGE%\entries" >nul
if not "%ERRORLEVEL%"=="1" (echo @@SCRIPT@@: SHA256SUMS has a malformed line& exit /b 1)
for /f "usebackq tokens=1,2,*" %%A in ("%@@P@@_STAGE%\entries") do (call :manifest_entry "%%A" "%%B" "%%C" || exit /b 1)
set @@P@@_SUM_> "%@@P@@_STAGE%\sums" 2>nul
exit /b 0

:manifest_entry
set "@@P@@_ENTRY=%~2" & if "%~2"=="" goto :malformed_line
if "%@@P@@_ENTRY:~0,1%"=="*" set "@@P@@_ENTRY=%@@P@@_ENTRY:~1%"
if not defined @@P@@_ENTRY goto :malformed_line
if not "%~3"=="" goto :malformed_line
if "%@@P@@_ENTRY:~-1%"=="." goto :malformed_line
if not "%@@P@@_ENTRY:~0,1%"=="." for /f "delims=." %%N in ("%@@P@@_ENTRY%") do for %%R in (CON PRN AUX NUL COM0 COM1 COM2 COM3 COM4 COM5 COM6 COM7 COM8 COM9 LPT0 LPT1 LPT2 LPT3 LPT4 LPT5 LPT6 LPT7 LPT8 LPT9) do if /i "%%N"=="%%R" goto :malformed_line
call :is_sha256 "%~1" || goto :malformed_line
if defined @@P@@_SUM_%@@P@@_ENTRY% (echo @@SCRIPT@@: SHA256SUMS has more than one entry for %@@P@@_ENTRY%& exit /b 1)
set "@@P@@_SUM_%@@P@@_ENTRY%=%~1"
exit /b 0
:malformed_line
echo @@SCRIPT@@: SHA256SUMS has a malformed line: "%~1" "%~2"
exit /b 1

:verify_staged_hash
rem The name has to be the same in case as well, which "if defined" does not see.
"%@@P@@_FINDSTR%" /b /l /c:"@@P@@_SUM_%~1=" "%@@P@@_STAGE%\sums" >nul || (echo @@SCRIPT@@: SHA256SUMS has no entry for %~1& exit /b 1)
call set "@@P@@_EXPECTED=%%@@P@@_SUM_%~1%%"
call :compute_sha256 "%~1" || exit /b 1
if /i not "%@@P@@_ACTUAL%"=="%@@P@@_EXPECTED%" (echo @@SCRIPT@@: SHA-256 verification failed for %~1& exit /b 1)
exit /b 0

:compute_sha256
set "@@P@@_ACTUAL="
"%@@P@@_CERTUTIL%" -hashfile "%@@P@@_STAGE%\%~1" SHA256 > "%@@P@@_STAGE%\hash" 2>nul || (echo @@SCRIPT@@: certutil gave no SHA-256 for "%~1"& exit /b 1)
for /f "usebackq skip=1 delims=" %%H in ("%@@P@@_STAGE%\hash") do if not defined @@P@@_ACTUAL set "@@P@@_ACTUAL=%%H"
if defined @@P@@_ACTUAL set "@@P@@_ACTUAL=%@@P@@_ACTUAL: =%"
call :is_sha256 "%@@P@@_ACTUAL%" || (echo @@SCRIPT@@: certutil gave no SHA-256 for "%~1"& exit /b 1)
exit /b 0

:is_sha256
set "@@P@@_H=%~1"
if "%@@P@@_H:~63,1%"=="" exit /b 1
if not "%@@P@@_H:~64,1%"=="" exit /b 1
for /f "delims=0123456789abcdefABCDEF" %%X in ("%@@P@@_H%") do exit /b 1
exit /b 0
