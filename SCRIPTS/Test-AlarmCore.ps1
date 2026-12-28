#requires -Version 7.2
[CmdletBinding()]
param([string]$Jdk)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath("$PSScriptRoot/..")
if ($Jdk) {
    $java = "$Jdk/bin/java"
    $javac = "$Jdk/bin/javac"
} else {
    $java = 'java'
    $javac = 'javac'
}
$src = "$root/SOURCE/app/src/main/java/com/omrade/alarmin"
$classes = New-Item -ItemType Directory -Force -Path "$root/BUILD/jvm"
$files = 'ScheduleCalendar','UpcomingPolicy','AlarmSearch','AlarmVibrationWave','AlarmGestures' |
    ForEach-Object { "$src/$_.java" }
$files += "$src/alarms/MinuteRotation.java","$src/clock/Stopwatch.java","$src/clock/TimerMath.java"
$tests = 'SearchTest','TimingTest','AlarmCoreTest','MinuteRotationTest','StopwatchTest','TimerMathTest'
$files += $tests | ForEach-Object { "$root/TESTING/jvm/$_.java" }
& $javac -encoding UTF-8 --release 17 -d $classes.FullName @files
if ($LASTEXITCODE) { throw 'JVM test compilation failed' }
foreach ($test in $tests) {
    & $java -cp $classes.FullName "com.omrade.alarmin.$test"
    if ($LASTEXITCODE) { throw "$test failed" }
}
