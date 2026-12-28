#requires -Version 7.2
$ErrorActionPreference='Stop'
# Package the instrumentation sources only. No signing, installation or test execution.
if (!$env:ANDROID_HOME) { throw 'Set ANDROID_HOME to the Android SDK directory.' }
$jar=Join-Path $env:ANDROID_HOME 'platforms/android-37.1/android.jar'
$tools=Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
if (!(Test-Path -LiteralPath $jar)) { throw 'Android SDK Platform 37.1 is required.' }
$dir=Join-Path $PSScriptRoot "../BUILD/probe-$([guid]::NewGuid().ToString('N').Substring(0,6))"
$test=Join-Path $PSScriptRoot '../TESTING'
New-Item -ItemType Directory -Path "$dir/classes" | Out-Null
& javac -encoding UTF-8 --release 17 -cp $jar -d "$dir/classes" "$test/AlarmProbe.java" "$test/DatabaseProbe.java" "$test/BootProbe.java" "$test/ExpressiveProbe.java" "$test/AboutProbe.java" "$test/SectionsProbe.java" "$test/TaskEditorProbe.java" "$test/SourceProbe.java" "$test/DialProbe.java" "$test/UpgradeProbe.java" "$test/FabProbe.java" "$test/ModeProbe.java" "$test/SimpleProbe.java" "$test/WheelProbe.java" "$test/Shots.java" "$test/ExpressiveTasksProbe.java" "$test/TimerProbe.java" "$test/WorldTimeProbe.java" "$test/StopwatchProbe.java" "$test/ClassicTasksProbe.java" "$test/WidgetProbe.java" "$test/SearchProbe.java" "$test/HistoryProbe.java" "$test/WatchKeysProbe.java" "$test/OpacityProbe.java" "$test/ChronoProbe.java" "$test/NavigationProbe.java" "$test/FaceThemeProbe.java" "$test/WidgetInfoProbe.java" "$test/WearProbe.java" "$test/DurationInputProbe.java" "$test/ProbeRunner.java"
if ($LASTEXITCODE){throw 'javac'}
& jar cf "$dir/helpers.jar" -C "$dir/classes" .
if ($LASTEXITCODE){throw 'jar'}
& "$tools/d8" --min-api 26 --lib $jar --output $dir "$dir/helpers.jar"
if ($LASTEXITCODE){throw 'd8'}
& "$tools/aapt2" link -I $jar --manifest "$test/AndroidManifest.xml" -o "$dir/probe.apk"
if ($LASTEXITCODE){throw 'aapt2'}
$z=[IO.Compression.ZipFile]::Open("$dir/probe.apk",'Update')
try { [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z,"$dir/classes.dex",'classes.dex') } finally { $z.Dispose() }
& "$tools/zipalign" -f 4 "$dir/probe.apk" "$dir/qa-unsigned.apk"
if ($LASTEXITCODE) { throw 'zipalign' }
Write-Output ([IO.Path]::GetFullPath("$dir/qa-unsigned.apk"))
