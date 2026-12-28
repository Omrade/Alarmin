#requires -Version 7.2
# Run after :app:processReleaseResources or :app:assembleRelease. No device needed.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$app = Join-Path (Split-Path -Parent $PSScriptRoot) 'SOURCE/app'
$main = Join-Path $app 'src/main'
$res = Join-Path $main 'res'
$compiled = Join-Path $app 'build/intermediates'
$package = 'com.omrade.alarmin'
$android = 'http://schemas.android.com/apk/res/android'
$manifest = Join-Path $compiled 'packaged_manifests/release/processReleaseManifestForPackage/AndroidManifest.xml'
$symbolFile = Join-Path $compiled 'runtime_symbol_list/release/processReleaseResources/R.txt'
if (!(Test-Path -LiteralPath $manifest) -or !(Test-Path -LiteralPath $symbolFile)) {
    throw 'Build :app:processReleaseResources before running the interface audit.'
}

function Read-ResourceXml([string] $File) {
    $doc = [System.Xml.XmlDocument]::new()
    $doc.XmlResolver = $null
    $doc.Load($File)
    return $doc
}

function Assert-Interface([bool] $Condition, [string] $Message) {
    if (!$Condition) { throw $Message }
}

$xmlFiles = @(Get-ChildItem -LiteralPath $res -File -Filter '*.xml' -Recurse)
foreach ($file in $xmlFiles) { $null = Read-ResourceXml $file.FullName }
$doc = Read-ResourceXml $manifest
$ns = [System.Xml.XmlNamespaceManager]::new($doc.NameTable)
$ns.AddNamespace('a', $android)
Assert-Interface ($doc.DocumentElement.GetAttribute('package') -ceq $package) 'Unexpected package'
Assert-Interface ($doc.SelectSingleNode('/manifest/uses-sdk').GetAttribute('minSdkVersion', $android) -eq '26') 'Unexpected minSdk'
$launchers = $doc.SelectNodes('/manifest/application/*[intent-filter[category[@a:name="android.intent.category.LAUNCHER"]]]', $ns)
Assert-Interface ($launchers.Count -eq 2) 'Expected exactly two launcher aliases'
Assert-Interface ($doc.SelectSingleNode('/manifest/application').GetAttribute('icon', $android) -ceq '@mipmap/ex_launcher') 'Expected Expressive system icon'
foreach ($api in 26,33) {
    $packageIcon = Read-ResourceXml (Join-Path $res "mipmap-anydpi-v$api/ex_launcher.xml")
    $mark = $packageIcon.SelectSingleNode('/adaptive-icon/foreground').GetAttribute('drawable', $android)
    Assert-Interface ($mark -ceq '@drawable/ex_app_foreground') "Expected Alarmin package mark on API $api"
}
$icons = @{ClassicLauncher='classic_launcher'; ExpressiveLauncher='ex_launcher'}
foreach ($node in $launchers) {
    $name = $node.GetAttribute('name', $android)
    $alias = $name.Split('.')[-1]
    Assert-Interface ($node.LocalName -eq 'activity-alias' -and $icons.ContainsKey($alias)) "Unexpected launcher $name"
    Assert-Interface ($node.GetAttribute('exported', $android) -eq 'true') "Launcher not exported $name"
    Assert-Interface ($node.GetAttribute('targetActivity', $android) -ceq "$package.RouterActivity") "Wrong target $name"
    Assert-Interface (($node.GetAttribute('enabled', $android) -eq 'true') -eq ($alias -eq 'ExpressiveLauncher')) "Unexpected default state $name"
    $icon = $icons[$alias]
    Assert-Interface ($node.GetAttribute('icon', $android) -ceq "@mipmap/$icon") "Wrong icon for $name"
    foreach ($api in 26,33) {
        $asset = Read-ResourceXml (Join-Path $res "mipmap-anydpi-v$api/$icon.xml")
        foreach ($part in 'foreground','background','monochrome') {
            if ($api -lt 33 -and $part -eq 'monochrome') { continue }
            $element = $asset.SelectSingleNode("/adaptive-icon/$part")
            Assert-Interface ($null -ne $element -and $element.HasAttribute('drawable', $android)) "Missing $part for $icon on API $api"
        }
    }
}
foreach ($component in 'RouterActivity','MainActivity','expressive.ExpressiveMainActivity','expressive.ClassicRhythmActivity','expressive.ClockToolsActivity','expressive.NavigationOrderActivity','expressive.SettingsSearchActivity','expressive.StopwatchHistoryActivity','expressive.StopwatchSaveActivity','expressive.WidgetOpacityActivity','alarms.AlarmAlertActivity') {
    $entry = $doc.SelectNodes("/manifest/application/activity[@a:name='$package.$component' and @a:exported='false']", $ns)
    Assert-Interface ($entry.Count -eq 1) "Missing or exposed private activity $component"
}

foreach ($style in 'classic','ex') {
    foreach ($section in 'alarm','tasks','events','stopwatch','timer','world') {
        $resource = "${style}_nav_$section"
        $vector = Read-ResourceXml (Join-Path $res "drawable/$resource.xml")
        Assert-Interface ($vector.DocumentElement.LocalName -eq 'vector') "Expected vector $resource"
    }
}
foreach ($component in 'TimerReceiver','ClockWidgetProvider') {
    $entry = $doc.SelectNodes("/manifest/application/receiver[@a:name='$package.clock.$component' and @a:exported='false']", $ns)
    Assert-Interface ($entry.Count -eq 1) "Missing or exposed private receiver $component"
}
$timer = $doc.SelectSingleNode("/manifest/application/service[@a:name='$package.clock.TimerSignalService' and @a:exported='false']", $ns)
Assert-Interface ($timer -and $timer.GetAttribute('foregroundServiceType', $android) -ceq 'mediaPlayback') 'Missing timer playback service'
$provider = Read-ResourceXml (Join-Path $res 'xml/clock_widget_provider.xml')
Assert-Interface ($provider.DocumentElement.GetAttribute('configure', $android) -ceq "$package.expressive.ClockWidgetActivity") 'Missing widget configuration'

# A disabled layout must have no seconds ticker. Enabled layouts use only host clocks.
Assert-Interface ($provider.DocumentElement.GetAttribute('updatePeriodMillis', $android) -ceq '0') 'Unexpected polling'
foreach ($name in 'classic','classic_dark','material') {
    $base = "widget_dial_$name"
    $off = Read-ResourceXml (Join-Path $res "layout/$base.xml")
    $old = Read-ResourceXml (Join-Path $res "layout/${base}_seconds.xml")
    $native = Read-ResourceXml (Join-Path $res "layout-v31/${base}_seconds.xml")
    Assert-Interface ($null -eq $off.SelectSingleNode('//include|//TextClock') -and
        $off.SelectSingleNode('//AnalogClock').GetAttribute('hand_second', $android) -ceq '@null') "Unexpected second hand in $name"
    Assert-Interface ($old.SelectSingleNode('//include').GetAttribute('layout') -ceq '@layout/widget_dial_second') "Missing old host hand in $name"
    Assert-Interface ($native.SelectSingleNode('//AnalogClock').GetAttribute('hand_second', $android) -ceq "@drawable/${base}_second") "Missing native hand in $name"
}
foreach ($name in 'dial_second','digit_mechanical_seconds','digit_modern_seconds','digit_mechanical','digit_modern') {
    $layout = Read-ResourceXml (Join-Path $res "layout/widget_$name.xml")
    $tickers = @($layout.SelectNodes('//TextClock') | Where-Object {
        $_.GetAttribute('format12Hour',$android) -ceq 'ss' -and $_.GetAttribute('format24Hour',$android) -ceq 'ss'
    })
    $expected = [int]($name -match '_seconds?$')
    Assert-Interface ($tickers.Count -eq $expected) "Unexpected ss clock count in $name"
}

# Both layouts must supply the same view IDs and assignment-compatible types to the shared Activity.
$shared = @{
    main_layout='RelativeLayout'
    alarm_alert_time_text='TextView'
    alarm_alert_time_ampm='TextView'
    alarm_alert_name='TextView'
    alarm_alert_stop_imagebutton='ImageButton'
    alarm_alert_snooze_textview='TextView'
}
$controls = Get-Content -LiteralPath (Join-Path $main 'java/com/omrade/alarmin/expressive/RingControls.java') -Raw
foreach ($screen in 'alarm_alert','expressive_alarm_alert') {
    $layout = Read-ResourceXml (Join-Path $res "layout/$screen.xml")
    $local = [System.Xml.XmlNamespaceManager]::new($layout.NameTable)
    $local.AddNamespace('a',$android)
    foreach ($id in $shared.Keys) {
        $views = $layout.SelectNodes("//*[@a:id='@id/$id' or @a:id='@+id/$id']", $local)
        Assert-Interface ($views.Count -eq 1) "Missing or repeated $screen/$id"
        $view = $views.Item(0)
        $base = $shared[$id]
        if ($view.LocalName -eq 'view') {
            $type = $view.GetAttribute('class').Split('$')[-1]
            Assert-Interface ($controls -cmatch "class\s+$type\s+extends\s+$base\b") "Wrong view type for $screen/$id"
        } else {
            Assert-Interface ($view.LocalName -ceq $base) "Wrong view type for $screen/$id"
        }
    }
}

# Check direct references against the release resource linker, excluding framework R.
$symbols = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($line in Get-Content -LiteralPath $symbolFile) {
    if ($line -cmatch '^int (\w+) (\w+) ') { $null = $symbols.Add($Matches[1] + '.' + $Matches[2]) }
}
$refs = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$sources = @(Get-ChildItem -LiteralPath (Join-Path $main 'kotlin/com/omrade/alarmin/expressive') -Filter '*.kt' -File)
Assert-Interface ($sources.Count -gt 0) 'No Compose source files'
foreach ($file in $sources) {
    $code = Get-Content -LiteralPath $file.FullName -Raw
    foreach ($ref in [regex]::Matches($code, '(?<!android\.)\bR\.(\w+\.\w+)')) {
        $null = $refs.Add($ref.Groups[1].Value)
    }
    Assert-Interface (!$code.Contains('com.gmail.sikambr.alarmius')) "Old package reference in $($file.Name)"
}
foreach ($ref in $refs) { Assert-Interface ($symbols.Contains($ref)) "Unknown Compose resource $ref" }
$expressive = Join-Path $main 'kotlin/com/omrade/alarmin/expressive'
$alarms = Get-Content -Raw -LiteralPath "$expressive/AlarmsScreen.kt"
$shell = Get-Content -Raw -LiteralPath "$expressive/ExpressiveMainActivity.kt"
Assert-Interface (!$alarms.Contains('item(key = "heading")') -and !$alarms.Contains('Действия с будильниками')) 'Duplicate alarm heading'
Assert-Interface ($shell.Contains('Изменить шаблон') -and $shell.Contains('EditorRoute(CustomInfo.ActionKind.TEMPLATE, 0)')) 'Missing app bar template action'
$sound = $alarms.IndexOf('AlarmSection(tr("Sound"')
$preview = $alarms.IndexOf('"Проверить сигнал"')
$vibration = $alarms.IndexOf('AlarmSection(tr("Vibration"')
Assert-Interface ($sound -ge 0 -and $sound -lt $preview -and $preview -lt $vibration -and $alarms.Contains('draft.write(preview)') -and $alarms.Contains('preview.setTesting(true)')) 'Unexpected preview placement or model'
Assert-Interface ($alarms.Contains('NextAlarm(nearest,')) 'Missing nearest card'
$add = Get-Content -Raw -LiteralPath "$expressive/AddList.kt"
Assert-Interface ($add.Contains('ExtendedFloatingActionButton(onClick = add') -and $add.Contains('shape = CircleShape') -and $add.Contains('UiSettings.iconOnly(')) 'Missing add button variant'
foreach ($section in 'Alarms', 'Tasks', 'Events') {
    $sectionSource = Get-Content -Raw -LiteralPath "$expressive/${section}Screen.kt"
    Assert-Interface (([regex]::Matches($sectionSource, 'AddList\(')).Count -eq 1) "Expected a single FAB on $section"
}
Write-Output "PASS $($xmlFiles.Count) XML files, 2 launcher aliases, 4 adaptive icons, 11 internal activities, 12 section vectors, timer and clock widget, 2 ring layouts, $($sources.Count) Kotlin files and $($refs.Count) Compose symbols."
Write-Output 'Static check only. Verify launcher refresh, typography, rotation, transport and ringing on physical devices.'
