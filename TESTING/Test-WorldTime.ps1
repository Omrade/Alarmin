#requires -Version 7.2
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot
$main = Join-Path $project 'SOURCE/app/src/main'
$java = 'java'
$javac = 'javac'
$classes = Join-Path $project 'BUILD/test-world-time'
[xml]$en = Get-Content "$main/res/values/world_time.xml" -Raw -Encoding utf8
[xml]$ru = Get-Content "$main/res/values-ru/world_time.xml" -Raw -Encoding utf8
$zones = @($en.SelectNodes("//string-array[@name='world_alias_ids']/item") | ForEach-Object InnerText)
if (($zones | Sort-Object -Unique).Count -ne $zones.Count) { throw 'Duplicate city IDs' }
foreach ($language in @($en, $ru)) {
    if ($zones.Count -ne $language.SelectNodes("//string-array[@name='world_alias_names']/item").Count) {
        throw 'Missing city translations'
    }
}
& $javac --release 17 -encoding UTF-8 -d $classes "$main/java/com/omrade/alarmin/clock/WorldTime.java" "$PSScriptRoot/WorldTimeHost.java"
if ($LASTEXITCODE) { throw 'WorldTime compilation' }
& $java -cp $classes WorldTimeHost @zones
if ($LASTEXITCODE) { throw 'WorldTime tests' }
