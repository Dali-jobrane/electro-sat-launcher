@echo off
setlocal
cd /d "%~dp0"
title Electro-Sat update
if not exist build mkdir build
set "LOG=build\update-log.txt"
echo Update started %date% %time% > "%LOG%"
where git >nul 2>nul
if errorlevel 1 set "ERR=Git was not found"
if errorlevel 1 goto failed
set "GIT_AUTHOR_NAME=Dali-jobrane"
set "GIT_AUTHOR_EMAIL=Dali-jobrane@users.noreply.github.com"
set "GIT_COMMITTER_NAME=Dali-jobrane"
set "GIT_COMMITTER_EMAIL=Dali-jobrane@users.noreply.github.com"
if exist "C:\Program Files\Java\jdk-17\bin\java.exe" set "JAVA_HOME=C:\Program Files\Java\jdk-17"
if exist "C:\Android\sdk\platforms" set "ANDROID_HOME=C:\Android\sdk"

rem Files that later versions replaced. They stay in the Git history.
if exist "app\src\main\java\com\electrosat\launcher\AppStore.java" del "app\src\main\java\com\electrosat\launcher\AppStore.java"
if exist "app\src\main\res\drawable\home_apps.xml" del "app\src\main\res\drawable\home_apps.xml"
if exist "app\src\main\res\drawable\launcher_settings.xml" del "app\src\main\res\drawable\launcher_settings.xml"
if exist "app\src\main\res\drawable\launcher_tune.xml" del "app\src\main\res\drawable\launcher_tune.xml"
if exist "app\src\main\res\drawable\tv_widget.xml" del "app\src\main\res\drawable\tv_widget.xml"
if exist "app\src\main\res\drawable-nodpi\electro_logo.png" del "app\src\main\res\drawable-nodpi\electro_logo.png"
if exist "app\src\main\res\drawable-nodpi\contact_qr.png" del "app\src\main\res\drawable-nodpi\contact_qr.png"
if exist "app\src\main\java\com\electrosat\launcher\Announcements.java" del "app\src\main\java\com\electrosat\launcher\Announcements.java"

echo [1/4] Building the APK. This can take a few minutes...
call gradlew.bat assembleRelease >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=The APK build failed"
if errorlevel 1 goto failed

echo [2/4] Preparing the code...
git fetch origin main >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=Could not reach GitHub"
if errorlevel 1 goto failed
if not exist ".git\rebase-merge" goto save
rem The last Codex update stopped half way. Keep its commit in a branch, then return to main.
git branch codex-backup refs/heads/main >> "%LOG%" 2>&1
git rebase --quit >> "%LOG%" 2>&1
git symbolic-ref HEAD refs/heads/main >> "%LOG%" 2>&1
git reset -q origin/main >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=Could not return to the main branch"
if errorlevel 1 goto failed

:save
rem The dashboard owns these files, so the GitHub copies win.
git checkout -q origin/main -- announcements.json >> "%LOG%" 2>&1
git cat-file -e origin/main:catalog.json >nul 2>nul
if not errorlevel 1 git checkout -q origin/main -- catalog.json >> "%LOG%" 2>&1
git cat-file -e origin/main:contact.json >nul 2>nul
if not errorlevel 1 git checkout -q origin/main -- contact.json >> "%LOG%" 2>&1
git add -A >> "%LOG%" 2>&1
git diff --cached --quiet
if not errorlevel 1 goto push
git commit -q -m "Update Electro-Sat Launcher" >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=Could not save the changes in Git"
if errorlevel 1 goto failed

:push
echo [3/4] Uploading to GitHub. Sign in if a window asks...
git pull -q --rebase origin main >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=GitHub has changes that conflict with this copy"
if errorlevel 1 goto failed
git push origin HEAD:main >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=GitHub refused the upload"
if errorlevel 1 goto failed
set "PAGE="
for /f %%c in ('git commit-tree HEAD:docs -m "Publish dashboard"') do set "PAGE=%%c"
if "%PAGE%"=="" set "ERR=Could not prepare the dashboard page"
if "%PAGE%"=="" goto failed
git push -f origin %PAGE%:refs/heads/gh-pages >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=The code was uploaded, but the dashboard page was not"
if errorlevel 1 goto failed

echo [4/4] Checking the release...
set "VER="
for /f "tokens=3" %%v in ('findstr /c:"versionName" app\build.gradle.kts') do set "VER=%%~v"
copy /y app\build\outputs\apk\release\app-release.apk Electro-Sat-Launcher.apk >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=The code was uploaded, but the APK file was not found"
if errorlevel 1 goto failed
rem The APK goes to its own branch, from which Claude attaches it to the release page.
set "BLOB="
set "TREE="
set "APK="
for /f %%b in ('git hash-object -w --no-filters Electro-Sat-Launcher.apk') do set "BLOB=%%b"
if exist ".git\apk-index" del ".git\apk-index"
set "GIT_INDEX_FILE=.git\apk-index"
git update-index --add --cacheinfo "100644,%BLOB%,Electro-Sat-Launcher.apk" >> "%LOG%" 2>&1
for /f %%t in ('git write-tree') do set "TREE=%%t"
set "GIT_INDEX_FILE="
for /f %%a in ('git commit-tree %TREE% -m "Electro-Sat Launcher %VER%"') do set "APK=%%a"
if "%APK%"=="" set "ERR=The code was uploaded, but the APK could not be prepared"
if "%APK%"=="" goto failed
git push -f origin %APK%:refs/heads/apk-build >> "%LOG%" 2>&1
if errorlevel 1 set "ERR=The code was uploaded, but the APK was not"
if errorlevel 1 goto failed

:done
echo RESULT: OK %VER% >> "%LOG%"
echo.
echo DONE. The code, the dashboard and the APK are on GitHub.
pause
exit /b 0

:failed
echo RESULT: %ERR% >> "%LOG%"
echo.
echo STOPPED: %ERR%
echo Nothing is lost. Tell Claude, who can read the details in %LOG%
pause
exit /b 1
