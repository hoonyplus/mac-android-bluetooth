#Requires -Version 5.1
<#
.SYNOPSIS
  Galaxy S7 (SM-G930S / herolte) LineageOS 17.1 (Android 10) / 18.1 (Android 11) 설치 도우미 - Windows

.DESCRIPTION
  이 스크립트가 자동으로 하는 일
    1) adb(platform-tools)가 없으면 Google 공식 ZIP을 tools\ 폴더에 내려받아 압축 해제
    2) files\ 폴더의 TWRP*.tar / lineage-*-herolte.zip / (선택) MindTheGapps / Odin / 삼성 USB 드라이버 점검 + SHA256 출력
    3) adb 연결 확인 및 모델 검증 (SM-G930* / herolte) - 다르면 즉시 중단
    4) 사전 백업(기본 실행, 건너뛸 수 있음): /sdcard 주요 폴더 adb pull -> backup\<YYYYMMDD_HHMM>\ + installed-apps.txt + (선택) adb backup
    5) 초기화 / Knox 영구 해제 경고 후 YES 입력 확인
    6) Odin / TWRP 단계별 안내, TWRP(adb) 연결 확인
    7) ZIP 파일 자동 전송 (adb push 또는 adb sideload) + 크기 / SHA256 검증
    8) 첫 부팅 후 LineageOS / Android 버전 자동 검증

  사람이 직접 해야 하는 일 (자동화하지 않음)
    - 폰 설정 (개발자 옵션: OEM 잠금 해제, USB 디버깅)
    - 폰 버튼 조합으로 다운로드 모드 / TWRP 진입
    - Odin에서 Start 클릭 (스크립트는 Odin 실행만 도와줍니다)
    - TWRP 터치: Format Data, Advanced Wipe, Install
    - 부트로더 / 리커버리 파티션 플래시 자동화는 벽돌 위험 때문에 일부러 하지 않습니다.

.PARAMETER FilesDir
  TWRP tar, LineageOS zip 등을 넣어 두는 폴더. 기본값: 이 스크립트 폴더 아래 files\

.NOTES
  실제 Windows PC + Galaxy S7 (SM-G930S) 실기기에서는 아직 검증하지 않았습니다.
  PowerShell 문법은 tree-sitter-powershell 파서로 검사했습니다. (UTF-8 BOM / CRLF)
#>
[CmdletBinding()]
param(
    [string]$FilesDir
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

try {
    $OutputEncoding = [System.Text.Encoding]::UTF8
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
} catch { }

if (-not $PSScriptRoot) {
    Write-Host '이 스크립트는 run.bat 으로 실행해 주세요.' -ForegroundColor Red
    exit 1
}

$Script:Root = $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($FilesDir)) { $FilesDir = Join-Path $Script:Root 'files' }
$Script:FilesDir   = $FilesDir
$Script:ToolsDir   = Join-Path $Script:Root 'tools'
$Script:BackupRoot = Join-Path $Script:Root 'backup'

$Script:BytesPerMB = 1048576
$Script:Line   = ('-' * 72) -join ''
$Script:LineEq = ('=' * 72) -join ''

$Script:Urls = [ordered]@{
    Twrp          = 'https://twrp.me/samsung/samsunggalaxys7.html'
    Lineage171    = 'https://xdaforums.com/t/stable-lineageos-17-1-for-galaxy-s7-build-44.3980101/'
    Lineage181    = 'https://www.getdroidtips.com/lineageos-18-galaxy-s7-s7-edge/'
    GappsWiki     = 'https://wiki.lineageos.org/gapps/'
    Gapps10       = 'https://github.com/MindTheGapps/10.0.0-arm64/releases/latest'
    Gapps11       = 'https://github.com/MindTheGapps/11.0.0-arm64/releases/latest'
    SamsungUsb    = 'https://developer.samsung.com/android-usb-driver'
    Odin          = 'https://xdaforums.com/t/odin3-v3-13-1.2711451/'
    PlatformTools = 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip'
    Releases      = 'https://github.com/hoonyplus/mac-android-bluetooth/releases'
    StockFirmware = 'https://www.sammobile.com/samsung/Galaxy-S7/firmware/SM-G930S/SKC/'
}

$Script:AdbPath     = $null
$Script:Serial      = $null
$Script:DeviceMode  = 'none'   # android | twrp | none
$Script:Model       = ''
$Script:DeviceCode  = ''
$Script:AndroidRel  = ''
$Script:LineageVer  = ''
$Script:TwrpVersion = ''
$Script:LineageZip  = $null
$Script:TwrpTar     = $null
$Script:GappsZip    = $null
$Script:OdinExe     = $null
$Script:Sideloaded  = $false

# ---------------------------------------------------------------------------
# 출력 / 입력 도우미
# ---------------------------------------------------------------------------
function Write-Head {
    param([string]$Text)
    Write-Host ''
    Write-Host $Script:LineEq -ForegroundColor DarkCyan
    Write-Host $Text -ForegroundColor Cyan
    Write-Host $Script:LineEq -ForegroundColor DarkCyan
}

function Write-Step {
    param([string]$Number, [string]$Title)
    Write-Host ''
    Write-Host ("[{0}] {1}" -f $Number, $Title) -ForegroundColor Yellow
    Write-Host $Script:Line -ForegroundColor DarkGray
}

function Write-Ok {
    param([string]$Text)
    Write-Host ('  [OK] ' + $Text) -ForegroundColor Green
}
function Write-Warn {
    param([string]$Text)
    Write-Host ('  [주의] ' + $Text) -ForegroundColor Yellow
}
function Write-Bad {
    param([string]$Text)
    Write-Host ('  [오류] ' + $Text) -ForegroundColor Red
}
function Write-Note {
    param([string]$Text)
    Write-Host ('  ' + $Text)
}
function Write-Dim {
    param([string]$Text)
    Write-Host ('  ' + $Text) -ForegroundColor DarkGray
}

function Write-Link {
    param([string]$Label, [string]$Url)
    Write-Host ('    {0,-30} {1}' -f $Label, $Url) -ForegroundColor DarkCyan
}

function Stop-UserAbort {
    Write-Host ''
    Write-Host '중단했습니다. 아무 것도 변경하지 않았습니다.' -ForegroundColor Yellow
    Write-Host '같은 폴더의 run.bat을 다시 실행하면 처음부터 다시 안내해 드립니다.' -ForegroundColor Yellow
    exit 0
}

function Read-Choice {
    param([string]$Prompt = '')
    if ($Prompt) { $s = Read-Host $Prompt } else { $s = Read-Host }
    if ($null -eq $s) { return '' }
    return $s.Trim()
}

function Wait-Continue {
    param([string]$Prompt = '계속하려면 Enter, 그만두려면 Q')
    $a = Read-Choice $Prompt
    if ($a -ieq 'q') { Stop-UserAbort }
}

function Read-YesNo {
    param([string]$Prompt, [bool]$Default = $true)
    $hint = if ($Default) { '[Y/n]' } else { '[y/N]' }
    while ($true) {
        $a = Read-Choice ('{0} {1}' -f $Prompt, $hint)
        if ($a -eq '') { return $Default }
        $t = $a.ToLower()
        if ($t -eq 'y' -or $t -eq 'yes' -or $t -eq '예' -or $t -eq '네') { return $true }
        if ($t -eq 'n' -or $t -eq 'no' -or $t -eq '아니오' -or $t -eq '아니요' -or $t -eq '아니') { return $false }
        if ($t -eq 'q') { Stop-UserAbort }
        Write-Host '  y 또는 n 만 입력해 주세요.' -ForegroundColor Yellow
    }
}

# ---------------------------------------------------------------------------
# adb 실행 도우미
# ---------------------------------------------------------------------------
function ConvertTo-ArgToken {
    param([string]$Value)
    if ($null -eq $Value) { return '""' }
    if ($Value.Length -gt 0 -and $Value -notmatch '[\s"]') { return $Value }
    $v = $Value -replace '(\\*)"', '$1$1\"'
    $v = $v -replace '(\\+)$', '$1$1'
    return '"' + $v + '"'
}

function Invoke-Adb {
    param(
        [string[]]$AdbArgs,
        [int]$TimeoutSec = 30
    )
    $result = [pscustomobject]@{ ExitCode = -1; StdOut = ''; StdErr = ''; TimedOut = $false }
    if (-not $Script:AdbPath) { $result.StdErr = 'adb 경로가 없습니다.'; return $result }
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $Script:AdbPath
    $psi.Arguments = (@($AdbArgs) | ForEach-Object { ConvertTo-ArgToken $_ }) -join ' '
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardOutputEncoding = [System.Text.Encoding]::UTF8
    $psi.StandardErrorEncoding = [System.Text.Encoding]::UTF8
    $p = New-Object System.Diagnostics.Process
    $p.StartInfo = $psi
    try {
        [void]$p.Start()
        $outTask = $p.StandardOutput.ReadToEndAsync()
        $errTask = $p.StandardError.ReadToEndAsync()
        if (-not $p.WaitForExit($TimeoutSec * 1000)) {
            $result.TimedOut = $true
            try { $p.Kill() } catch { }
        } else {
            $p.WaitForExit()
            $result.ExitCode = $p.ExitCode
        }
        try { $result.StdOut = $outTask.Result } catch { }
        try { $result.StdErr = $errTask.Result } catch { }
    } catch {
        $result.StdErr = $_.Exception.Message
    } finally {
        try { $p.Dispose() } catch { }
    }
    return $result
}

function Invoke-AdbLive {
    param([string[]]$AdbArgs)
    if (-not $Script:AdbPath) { return -1 }
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $Script:AdbPath @AdbArgs | Out-Host
        if ($null -eq $LASTEXITCODE) { return 0 }
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $old
    }
}

function Get-AdbDeviceList {
    $list = @()
    $r = Invoke-Adb -AdbArgs @('devices') -TimeoutSec 20
    if (-not $r.StdOut) { return $list }
    foreach ($line in ($r.StdOut -split "`r?`n")) {
        $t = $line.Trim()
        if ($t -eq '') { continue }
        if ($t -like 'List of devices*') { continue }
        if ($t -like 'adb server*') { continue }
        if ($t -like '*daemon*') { continue }
        $parts = @($t -split '\s+')
        if ($parts.Count -ge 2) {
            $list += [pscustomobject]@{ Serial = $parts[0]; State = $parts[1] }
        }
    }
    return $list
}

function Get-DeviceProp {
    param([string]$PropName)
    if (-not $Script:Serial) { return '' }
    $r = Invoke-Adb -AdbArgs @('-s', $Script:Serial, 'shell', 'getprop', $PropName) -TimeoutSec 20
    if ($r.ExitCode -ne 0) { return '' }
    if ($null -eq $r.StdOut) { return '' }
    return $r.StdOut.Trim()
}

function Resolve-AdbPath {
    $cands = @(
        (Join-Path $Script:ToolsDir 'platform-tools\adb.exe'),
        (Join-Path $Script:ToolsDir 'adb.exe')
    )
    foreach ($c in $cands) {
        if (Test-Path -LiteralPath $c) { return $c }
    }
    $cmd = Get-Command 'adb.exe' -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

# ---------------------------------------------------------------------------
# files\ 폴더 점검
# ---------------------------------------------------------------------------
function Get-FilesInventory {
    $inv = [pscustomobject]@{
        Lineage  = $null
        Twrp     = $null
        Gapps    = $null
        OdinExe  = $null
        OdinZip  = $null
        Driver   = $null
        Warnings = @()
    }
    if (-not (Test-Path -LiteralPath $Script:FilesDir)) { return $inv }
    $all = @(Get-ChildItem -LiteralPath $Script:FilesDir -File -ErrorAction SilentlyContinue | Sort-Object Name)

    # --- LineageOS ZIP ---
    $lineageZips = @($all | Where-Object { $_.Name -match '^lineage-.*\.zip$' })
    $herolteZip = @($lineageZips | Where-Object { $_.Name -match 'herolte' })
    if ($herolteZip.Count -gt 0) {
        $inv.Lineage = $herolteZip | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($herolteZip.Count -gt 1) {
            $inv.Warnings += ("lineage ZIP이 여러 개입니다({0}개) - 가장 최근 파일을 사용합니다: {1}" -f $herolteZip.Count, $inv.Lineage.Name)
        }
    } elseif ($lineageZips.Count -gt 0) {
        $inv.Warnings += ("lineage ZIP이 있지만 herolte용이 아닙니다(이름에 herolte 없음): {0} - 다른 기기용일 수 있어 사용하지 않습니다." -f $lineageZips[0].Name)
    }

    # --- TWRP .tar ---
    $twrpTars = @($all | Where-Object { $_.Name -match '^twrp.*\.tar(\.md5)?$' })
    $herolteTar = @($twrpTars | Where-Object { $_.Name -match 'herolte' })
    if ($herolteTar.Count -gt 0) {
        $inv.Twrp = $herolteTar | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($herolteTar.Count -gt 1) {
            $inv.Warnings += ("TWRP tar가 여러 개입니다({0}개) - 가장 최근 파일을 사용합니다: {1}" -f $herolteTar.Count, $inv.Twrp.Name)
        }
    } elseif ($twrpTars.Count -gt 0) {
        $inv.Warnings += ("TWRP tar가 있지만 herolte용이 아닙니다: {0} - 사용하지 않습니다." -f $twrpTars[0].Name)
    }

    # --- GApps (선택) ---
    $gapps = @($all | Where-Object { $_.Name -match '(mindthegapps|gapps).*\.zip$' })
    if ($gapps.Count -gt 0) {
        $inv.Gapps = $gapps | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($gapps.Count -gt 1) {
            $inv.Warnings += ("GApps ZIP이 여러 개입니다({0}개) - 가장 최근 파일을 사용합니다: {1}" -f $gapps.Count, $inv.Gapps.Name)
        }
    }

    # --- GApps 버전 일치 경고 ---
    if ($inv.Gapps -and $inv.Lineage) {
        $expectMajor = $null
        if ($inv.Lineage.Name -match '^lineage-17') { $expectMajor = '10' }
        elseif ($inv.Lineage.Name -match '^lineage-18') { $expectMajor = '11' }
        if ($expectMajor -and ($inv.Gapps.Name -notmatch ('-' + $expectMajor + '\.'))) {
            $inv.Warnings += ("GApps가 LineageOS의 Android 버전과 맞지 않을 수 있습니다: Lineage={0} (Android {1} 필요) / GApps={2}" -f $inv.Lineage.Name, $expectMajor, $inv.Gapps.Name)
        }
    }

    # --- Odin ---
    $odinExes = @($all | Where-Object { $_.Name -match '^odin.*\.exe$' })
    $odinZips = @($all | Where-Object { $_.Name -match '^odin.*\.zip$' })
    if ($odinExes.Count -gt 0) {
        $inv.OdinExe = $odinExes[0].FullName
    } elseif ($odinZips.Count -gt 0) {
        $inv.OdinZip = $odinZips[0]
    }
    $odinTools = Join-Path $Script:ToolsDir 'odin'
    if (-not $inv.OdinExe) {
        if ($inv.OdinZip) {
            try {
                if (-not (Test-Path -LiteralPath $odinTools)) { New-Item -ItemType Directory -Force -Path $odinTools | Out-Null }
                $found = @(Get-ChildItem -LiteralPath $odinTools -Recurse -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^odin.*\.exe$' } | Select-Object -First 1)
                if ($found.Count -eq 0) {
                    Expand-Archive -Path $inv.OdinZip.FullName -DestinationPath $odinTools -Force
                    $found = @(Get-ChildItem -LiteralPath $odinTools -Recurse -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^odin.*\.exe$' } | Select-Object -First 1)
                }
                if ($found.Count -gt 0) { $inv.OdinExe = $found[0].FullName }
            } catch {
                $inv.Warnings += ("Odin ZIP을 풀지 못했습니다: {0}" -f $_.Exception.Message)
            }
        } elseif (Test-Path -LiteralPath $odinTools) {
            $found = @(Get-ChildItem -LiteralPath $odinTools -Recurse -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^odin.*\.exe$' } | Select-Object -First 1)
            if ($found.Count -gt 0) { $inv.OdinExe = $found[0].FullName }
        }
    }

    # --- 삼성 USB 드라이버 (선택) ---
    $drv = @($all | Where-Object { $_.Name -match 'samsung.*usb.*driver|usb.*driver.*samsung' })
    if ($drv.Count -gt 0) { $inv.Driver = $drv[0] }

    return $inv
}

function Show-FileEntry {
    param([string]$Label, $File, [bool]$Required)
    if ($null -eq $File) {
        if ($Required) { Write-Host ("  [없음] {0} - 필수" -f $Label) -ForegroundColor Red }
        else { Write-Host ("  [없음] {0} - 선택" -f $Label) -ForegroundColor Yellow }
        return
    }
    $mb = [math]::Round($File.Length / $Script:BytesPerMB, 1)
    Write-Host ("  [파일] {0}: {1}  ({2} MB)" -f $Label, $File.Name, $mb)
    try {
        $hash = (Get-FileHash -LiteralPath $File.FullName -Algorithm SHA256).Hash.ToLower()
        Write-Dim ('SHA256: ' + $hash)
    } catch {
        Write-Warn ('SHA256 계산 실패: ' + $_.Exception.Message)
    }
}

function Show-Inventory {
    param($Inv)
    Write-Host ("  files 폴더: {0}" -f $Script:FilesDir)
    Show-FileEntry 'LineageOS ZIP (필수)' $Inv.Lineage $true
    Show-FileEntry 'TWRP tar (필수)' $Inv.Twrp $true
    Show-FileEntry 'GApps ZIP (선택)' $Inv.Gapps $false
    if ($Inv.OdinExe) {
        Write-Host ("  [파일] Odin (선택): {0}" -f $Inv.OdinExe)
    } elseif ($Inv.OdinZip) {
        Write-Host ("  [파일] Odin ZIP (선택): {0} - 압축을 풀지 못했습니다(직접 풀어서 exe를 files에 두세요)" -f $Inv.OdinZip.Name) -ForegroundColor Yellow
    } else {
        Write-Host '  [없음] Odin (선택) - TWRP 플래싱에 필요합니다' -ForegroundColor Yellow
    }
    if ($Inv.Driver) {
        Write-Host ("  [파일] 삼성 USB 드라이버 (선택): {0}" -f $Inv.Driver.Name)
    } else {
        Write-Host '  [없음] 삼성 USB 드라이버 (선택) - PC가 폰을 못 찾으면 설치하세요' -ForegroundColor Yellow
    }
    if ($Inv.Lineage -and $Inv.Lineage.Length -lt (200 * $Script:BytesPerMB)) {
        Write-Warn ("LineageOS ZIP이 200MB 미만({0} MB)입니다 - 다운로드가 덜 끝났을 수 있습니다." -f [math]::Round($Inv.Lineage.Length / $Script:BytesPerMB, 1))
    }
}

# ---------------------------------------------------------------------------
# 사전 백업 (선택형 Step 0)
# ---------------------------------------------------------------------------
function Invoke-DeviceBackup {
    $stamp = Get-Date -Format 'yyyyMMdd_HHmm'
    $dest = Join-Path $Script:BackupRoot $stamp
    $suffix = 1
    while (Test-Path -LiteralPath $dest) {
        $dest = Join-Path $Script:BackupRoot ($stamp + '_' + $suffix)
        $suffix = $suffix + 1
    }
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    Write-Ok ('백업 폴더: ' + $dest)
    Write-Host ''

    $folders = @('DCIM', 'Pictures', 'Download', 'Documents', 'Music', 'Movies', 'VoiceRecorder', 'Recordings', 'Alarms', 'Ringtones', 'Notifications', 'Podcasts', 'Books', 'Screenshots', 'Samsung', 'KakaoTalk', 'WhatsApp', 'Telegram', 'Android/media')
    $summary = New-Object System.Collections.Generic.List[string]
    $summary.Add('Backup time : ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
    $summary.Add(('Device      : {0} / {1} / Android {2}' -f $Script:Model, $Script:DeviceCode, $Script:AndroidRel))
    $summary.Add('Folder      : ' + $dest)
    $summary.Add('')
    $summary.Add('--- /sdcard folders ---')

    Write-Host '  /sdcard 폴더 확인 및 복사 (있는 폴더만, 용량에 따라 시간이 걸립니다)...'
    foreach ($f in $folders) {
        $remote = '/sdcard/' + $f
        $chk = Invoke-Adb -AdbArgs @('-s', $Script:Serial, 'shell', 'ls', '-d', $remote) -TimeoutSec 20
        $stderrOk = [string]::IsNullOrEmpty($chk.StdErr) -or ($chk.StdErr -notmatch 'No such file')
        $exists = ($chk.ExitCode -eq 0) -and $stderrOk -and ($chk.StdOut -match '/sdcard')
        if (-not $exists) {
            Write-Host ("    - {0,-16} 없음 (건너뜀)" -f $f) -ForegroundColor DarkGray
            $summary.Add(("{0,-16} : 없음 (건너뜀)" -f $f))
            continue
        }
        $localPath = Join-Path $dest ($f.Replace('/', '\'))
        $localParent = Split-Path -Parent $localPath
        if (-not (Test-Path -LiteralPath $localParent)) { New-Item -ItemType Directory -Force -Path $localParent | Out-Null }
        Write-Host ("    -> adb pull /sdcard/{0}  ..." -f $f) -ForegroundColor Cyan
        $rc = Invoke-AdbLive -AdbArgs @('-s', $Script:Serial, 'pull', $remote, $localParent)
        if ($rc -ne 0) {
            Write-Warn ("adb pull 실패 (exit {0}): {1}" -f $rc, $remote)
            $summary.Add(("{0,-16} : pull 실패 (exit {1})" -f $f, $rc))
            continue
        }
        $files = @(Get-ChildItem -LiteralPath $localPath -Recurse -File -ErrorAction SilentlyContinue)
        $bytes = [int64]0
        foreach ($fi in $files) { $bytes += $fi.Length }
        $mb = [math]::Round($bytes / $Script:BytesPerMB, 1)
        Write-Ok ("{0,-16}: 파일 {1}개, {2} MB" -f $f, $files.Count, $mb)
        $summary.Add(("{0,-16} : 파일 {1}개, {2} MB" -f $f, $files.Count, $mb))
    }

    Write-Host ''
    Write-Host '  설치된 앱(서드파티) 목록 저장 중...'
    $pkg = Invoke-Adb -AdbArgs @('-s', $Script:Serial, 'shell', 'pm', 'list', 'packages', '-3') -TimeoutSec 60
    $pkgFile = Join-Path $dest 'installed-apps.txt'
    $pkgText = ''
    if ($pkg.StdOut) { $pkgText = ($pkg.StdOut -replace "`r`n", "`n").Trim() }
    if ($pkg.ExitCode -eq 0 -and $pkgText -ne '') {
        [System.IO.File]::WriteAllText($pkgFile, ($pkgText + "`n"), [System.Text.UTF8Encoding]::new($false))
        $pkgCount = @($pkgText -split "`n" | Where-Object { $_ -match '^package:' }).Count
        Write-Ok ("installed-apps.txt 저장 (서드파티 앱 {0}개)" -f $pkgCount)
        $summary.Add('')
        $summary.Add(("installed-apps.txt : 서드파티 앱 {0}개" -f $pkgCount))
    } else {
        Write-Warn ("앱 목록을 가져오지 못했습니다. (exit {0}) {1}" -f $pkg.ExitCode, $pkg.StdErr.Trim())
        $summary.Add('installed-apps.txt : 실패')
    }

    Write-Host ''
    Write-Host '  [선택] adb backup (backup.ab) - 기본값은 실행 안 함' -ForegroundColor Yellow
    Write-Host '   - 안드로이드 8에서 대개 빈 파일이 되거나 실패합니다.'
    Write-Host '   - 카카오톡 대화, 은행/인증 앱 데이터, 문자(SMS/MMS), 인증서, 로그인 세션은 포함되지 않습니다.'
    Write-Host '   - 실행하면 폰 화면에 [내 데이터 백업] 버튼이 떠서 직접 눌러야 합니다.'
    if (Read-YesNo -Prompt '  adb backup도 시도해 볼까요?' -Default $false) {
        $abPath = Join-Path $dest 'backup.ab'
        Write-Host '  폰 화면에서 [내 데이터 백업]을 누르세요... (최대 10분)'
        $rcAb = Invoke-AdbLive -AdbArgs @('-s', $Script:Serial, 'backup', '-apk', '-shared', '-all', '-f', $abPath)
        if (Test-Path -LiteralPath $abPath) {
            $abLen = (Get-Item -LiteralPath $abPath).Length
            if ($abLen -gt 1024) {
                Write-Ok ("backup.ab 생성: {0} MB (exit {1}) - 내용이 제대로 들어갔는지는 보장되지 않습니다." -f [math]::Round($abLen / $Script:BytesPerMB, 2), $rcAb)
                $summary.Add(("backup.ab : {0} MB (exit {1})" -f [math]::Round($abLen / $Script:BytesPerMB, 2), $rcAb))
            } else {
                Write-Warn ("backup.ab 파일이 비어 있습니다({0} bytes). 실패로 보시면 됩니다." -f $abLen)
                $summary.Add(("backup.ab : 비어 있음 ({0} bytes, exit {1})" -f $abLen, $rcAb))
            }
        } else {
            Write-Warn ("backup.ab 파일이 만들어지지 않았습니다 (exit {0})." -f $rcAb)
            $summary.Add(("backup.ab : 생성되지 않음 (exit {0})" -f $rcAb))
        }
    } else {
        $summary.Add('backup.ab : 실행 안 함')
    }

    $summary.Add('')
    $summary.Add('완전 백업은 별도로: Samsung Smart Switch(PC) / 삼성 계정 백업(설정 > 계정 및 백업) / 카카오톡 채팅 백업')
    $sumPath = Join-Path $dest 'summary.txt'
    [System.IO.File]::WriteAllText($sumPath, (($summary -join "`r`n") + "`r`n"), [System.Text.UTF8Encoding]::new($true))
    Write-Host ''
    Write-Ok ('백업 요약: ' + $sumPath)
    Write-Dim 'backup 폴더는 .gitignore 로 Git 업로드에서 제외됩니다.'
    Wait-Continue '  백업을 확인했으면 Enter / 그만두려면 Q'
}

# ===========================================================================
# 본문 시작
# ===========================================================================
try { Clear-Host } catch { }

Write-Host ''
Write-Host '  ============================================================' -ForegroundColor DarkCyan
Write-Host '   Galaxy S7 (SM-G930S / herolte) LineageOS 설치 도우미 - Windows' -ForegroundColor Cyan
Write-Host '   LineageOS 17.1 (Android 10) 또는 18.1 (Android 11)' -ForegroundColor Cyan
Write-Host '  ============================================================' -ForegroundColor DarkCyan
Write-Host '   저장소: https://github.com/hoonyplus/mac-android-bluetooth  (s7-lineageos 폴더)' -ForegroundColor DarkGray
Write-Host '   ※ adb로 파일 검사 / 백업 / 전송 / 검증까지 합니다.' -ForegroundColor DarkGray
Write-Host '     Odin / TWRP 버튼 조작은 사람이 직접 합니다 (화면 안내를 따라 하세요).' -ForegroundColor DarkGray

if (-not (Test-Path -LiteralPath $Script:FilesDir)) { New-Item -ItemType Directory -Force -Path $Script:FilesDir | Out-Null }
if (-not (Test-Path -LiteralPath $Script:ToolsDir)) { New-Item -ItemType Directory -Force -Path $Script:ToolsDir | Out-Null }

# ---------------------------------------------------------------------------
Write-Step '1/10' '도구 준비 - adb (platform-tools)'
$Script:AdbPath = Resolve-AdbPath
if ($Script:AdbPath) {
    Write-Ok ('adb 준비됨: ' + $Script:AdbPath)
} else {
    Write-Note 'adb가 없습니다. Google 공식 platform-tools ZIP을 받아 tools 폴더에 풀겠습니다. (약 15MB)'
    Write-Link 'platform-tools (Google)' $Script:Urls.PlatformTools
    if (-not (Read-YesNo -Prompt '  지금 다운로드할까요?' -Default $true)) {
        Write-Warn 'adb 없이는 진행할 수 없습니다. 직접 받아 tools\platform-tools\adb.exe 위치에 풀어 두고 다시 실행하세요.'
        Stop-UserAbort
    }
    $zipPath = Join-Path $Script:ToolsDir 'platform-tools-latest-windows.zip'
    try {
        try {
            [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
        } catch { }
        Write-Note '다운로드 중...'
        Invoke-WebRequest -Uri $Script:Urls.PlatformTools -OutFile $zipPath -UseBasicParsing
        Write-Note '압축 해제 중...'
        Expand-Archive -Path $zipPath -DestinationPath $Script:ToolsDir -Force
        $adbExe = Join-Path $Script:ToolsDir 'platform-tools\adb.exe'
        if (Test-Path -LiteralPath $adbExe) {
            Remove-Item -LiteralPath $zipPath -Force -ErrorAction SilentlyContinue
            $Script:AdbPath = $adbExe
            Write-Ok ('adb 준비 완료: ' + $adbExe)
        } else {
            Write-Bad '압축은 풀렸지만 tools\platform-tools\adb.exe 를 찾지 못했습니다.'
            exit 1
        }
    } catch {
        Write-Bad ('다운로드/압축 해제 실패: ' + $_.Exception.Message)
        Write-Note ('직접 받아서: ' + $Script:Urls.PlatformTools)
        Write-Note ('받은 ZIP을 ' + $Script:ToolsDir + ' 에 풀면 tools\platform-tools\adb.exe 가 생깁니다. 그 뒤 다시 실행하세요.')
        exit 1
    }
}
$ver = Invoke-Adb -AdbArgs @('version') -TimeoutSec 15
if ($ver.ExitCode -eq 0 -and $ver.StdOut) {
    $firstLine = @($ver.StdOut -split "`r?`n")[0]
    Write-Dim $firstLine
} else {
    Write-Warn 'adb version 확인 실패'
}

# ---------------------------------------------------------------------------
Write-Step '2/10' 'files 폴더 점검 (TWRP tar / LineageOS zip / GApps / Odin / 드라이버 + SHA256)'
Write-Dim ('받은 파일은 여기에 넣으세요: ' + $Script:FilesDir)
while ($true) {
    $inv = Get-FilesInventory
    Show-Inventory $inv
    if ($inv.Warnings.Count -gt 0) {
        foreach ($w in $inv.Warnings) { Write-Warn $w }
    }
    $requiredMissing = @()
    if (-not $inv.Lineage) { $requiredMissing += 'LineageOS herolte ZIP  (lineage-17.1-*-herolte.zip 또는 lineage-18.1-*-herolte.zip)' }
    if (-not $inv.Twrp)    { $requiredMissing += 'TWRP herolte .tar  (twrp-*-herolte.img.tar)' }

    if ($requiredMissing.Count -eq 0) {
        if ($inv.Warnings.Count -gt 0) {
            if (-not (Read-YesNo -Prompt '  경고가 있지만 이대로 진행할까요?' -Default $false)) { Stop-UserAbort }
        }
        break
    }

    Write-Bad '필수 파일이 없습니다:'
    foreach ($m in $requiredMissing) { Write-Host ('    - ' + $m) -ForegroundColor Red }
    Write-Host ''
    Write-Host '  받는 곳:'
    Write-Link 'TWRP (herolte)' $Script:Urls.Twrp
    Write-Link 'LineageOS 17.1 (Android 10)' $Script:Urls.Lineage171
    Write-Link 'LineageOS 18.1 (Android 11)' $Script:Urls.Lineage181
    Write-Link 'MindTheGapps (선택) 안내' $Script:Urls.GappsWiki
    Write-Link 'MindTheGapps Android 10' $Script:Urls.Gapps10
    Write-Link 'MindTheGapps Android 11' $Script:Urls.Gapps11
    Write-Link 'Odin3 (Windows)' $Script:Urls.Odin
    Write-Link '삼성 USB 드라이버' $Script:Urls.SamsungUsb
    Write-Host ''
    Write-Host '  파일 이름 규칙 (자동 인식):'
    Write-Host '    TWRP      : twrp-*-herolte.img.tar'
    Write-Host '    LineageOS : lineage-17.1-*-herolte.zip  또는  lineage-18.1-*-herolte.zip'
    Write-Host '    GApps     : MindTheGapps-*.zip  (선택, LineageOS의 Android 버전과 일치해야 함)'
    Write-Host '    Odin      : Odin*.zip 또는 Odin*.exe  (선택)'
    Write-Host '    드라이버   : SAMSUNG_USB_Driver*.zip/.exe 등  (선택)'
    Write-Host ''
    $act = Read-Choice '  [O] 안내 페이지를 브라우저로 열기 / [R] 다시 검사(기본, Enter) / [Q] 종료'
    if ($act -ieq 'o') {
        $toOpen = @($Script:Urls.Twrp, $Script:Urls.Lineage171, $Script:Urls.Lineage181)
        if (-not $inv.Gapps) { $toOpen += $Script:Urls.GappsWiki }
        if (-not $inv.OdinExe) { $toOpen += $Script:Urls.Odin }
        if (-not $inv.Driver) { $toOpen += $Script:Urls.SamsungUsb }
        foreach ($u in $toOpen) {
            try { Start-Process $u -ErrorAction Stop } catch { Write-Note ('브라우저를 열지 못했습니다. 직접 여세요: ' + $u) }
        }
        Write-Note '브라우저에서 파일을 받아 files 폴더에 넣은 뒤 Enter를 누르면 다시 검사합니다.'
        Wait-Continue '  파일을 넣었으면 Enter / 종료 Q'
        continue
    }
    if ($act -ieq 'q') { Stop-UserAbort }
    # 그 외(Enter / R) -> 다시 검사
}
$Script:LineageZip = $inv.Lineage
$Script:TwrpTar    = $inv.Twrp
$Script:GappsZip   = $inv.Gapps
$Script:OdinExe    = $inv.OdinExe
Write-Ok '필수 파일 확인 완료'

# ---------------------------------------------------------------------------
Write-Step '3/10' '폰 연결 & 모델 검증 (SM-G930* / herolte)'
Write-Host '  폰에서 먼저: [설정 > 휴대전화 정보 > 소프트웨어 정보 > 빌드 번호] 7번 탭 -> [개발자 옵션] -> [USB 디버깅] ON'
Write-Host '  데이터 전송 USB 케이블로 PC에 연결하고, 폰 화면의 [USB 디버깅 허용] 창에서 [허용]을 누르세요.'
Write-Host ''
$deviceHelpShown = $false
while ($true) {
    $devs = @(Get-AdbDeviceList)
    $pick = $null
    if ($devs.Count -gt 1) {
        Write-Warn ("adb 기기가 {0}개 연결되어 있습니다:" -f $devs.Count)
        foreach ($d in $devs) { Write-Host ('      - ' + $d.Serial + '  ' + $d.State) }
        $pick = $devs | Where-Object { $_.State -eq 'device' -or $_.State -eq 'recovery' } | Select-Object -First 1
        if (-not $pick) { $pick = $devs[0] }
    } elseif ($devs.Count -eq 1) {
        $pick = $devs[0]
    }

    if ($null -eq $pick) {
        Write-Warn '연결된 adb 기기가 없습니다.'
        if (-not $deviceHelpShown) {
            $deviceHelpShown = $true
            Write-Host '  확인할 것:'
            Write-Host '   1) 폰: 설정 > 휴대전화 정보 > 소프트웨어 정보 > 빌드 번호 7번 탭 -> 개발자 옵션 표시'
            Write-Host '   2) 폰: 개발자 옵션 > USB 디버깅 ON'
            Write-Host '   3) 데이터 전송이 되는 USB 케이블로 PC에 직결 (충전 전용 케이블 X, USB 허브 X)'
            Write-Host '   4) 폰 화면의 [USB 디버깅 허용] 창에서 [허용] ( [항상 허용] 체크 )'
            Write-Host '   5) 삼성 USB 드라이버가 필요할 수 있음:'
            Write-Link '삼성 USB 드라이버' $Script:Urls.SamsungUsb
        }
        $act = Read-Choice '  [R] 다시 확인(Enter) / [H] 드라이버 페이지 열기 / [Q] 종료'
        if ($act -ieq 'h') {
            try { Start-Process $Script:Urls.SamsungUsb -ErrorAction Stop } catch { Write-Note ('직접 여세요: ' + $Script:Urls.SamsungUsb) }
            Wait-Continue '  드라이버를 설치했으면 Enter / 종료 Q'
            continue
        }
        if ($act -ieq 'q') { Stop-UserAbort }
        continue
    }

    Write-Note ('기기: ' + $pick.Serial + '   상태: ' + $pick.State)

    if ($pick.State -eq 'unauthorized') {
        Write-Warn '폰 화면의 [USB 디버깅 허용] 창에서 [허용]을 누르세요. 창이 안 보이면 케이블을 다시 꽂으세요.'
        Wait-Continue '  허용한 뒤 Enter / 종료 Q'
        continue
    }
    if ($pick.State -eq 'offline') {
        Write-Warn '기기가 offline 상태입니다. adb 서버를 재시작하고 다시 확인합니다.'
        [void](Invoke-Adb -AdbArgs @('kill-server') -TimeoutSec 15)
        Wait-Continue '  케이블을 다시 연결한 뒤 Enter / 종료 Q'
        continue
    }
    if ($pick.State -eq 'sideload') {
        Write-Warn '폰이 TWRP [ADB Sideload] 화면에 있습니다. 뒤로 가서 TWRP 메인 화면으로 돌아온 뒤 Enter를 누르세요.'
        Wait-Continue '  TWRP 메인 화면에서 Enter / 종료 Q'
        continue
    }
    if ($pick.State -ne 'device' -and $pick.State -ne 'recovery') {
        Write-Warn ('알 수 없는 adb 상태입니다: ' + $pick.State)
        Wait-Continue '  Enter로 다시 확인 / 종료 Q'
        continue
    }

    $Script:Serial = $pick.Serial
    $model = Get-DeviceProp 'ro.product.model'
    $device = Get-DeviceProp 'ro.product.device'
    $rel = Get-DeviceProp 'ro.build.version.release'
    $twrpV = Get-DeviceProp 'ro.twrp.version'
    $twrpBoot = Get-DeviceProp 'ro.twrp.boot'
    $lineageV = Get-DeviceProp 'ro.lineage.version'
    if (-not $lineageV) { $lineageV = Get-DeviceProp 'ro.lineage.build.version' }
    if (-not $lineageV) { $lineageV = Get-DeviceProp 'ro.cm.version' }

    if ([string]::IsNullOrWhiteSpace($model) -and [string]::IsNullOrWhiteSpace($device) -and [string]::IsNullOrWhiteSpace($rel)) {
        Write-Warn '기기 속성을 읽지 못했습니다. (TWRP 부팅 직후 adb가 아직 준비 중일 수 있습니다)'
        Wait-Continue '  몇 초 뒤 Enter / 종료 Q'
        continue
    }

    Write-Host ('    모델 (ro.product.model)   : ' + $model)
    Write-Host ('    기기 (ro.product.device)  : ' + $device)
    Write-Host ('    Android (ro.build.version): ' + $rel)
    if ($twrpV) { Write-Host ('    TWRP 버전                 : ' + $twrpV) }
    if ($twrpBoot -eq '1' -and -not $twrpV) { Write-Host '    TWRP 감지 (ro.twrp.boot=1)' }
    if ($lineageV) { Write-Host ('    LineageOS 버전            : ' + $lineageV) }

    $isTwrp = ($pick.State -eq 'recovery') -or ($twrpV -ne '') -or ($twrpBoot -eq '1')
    $deviceOk = ($device -ieq 'herolte')
    $modelOk = ($model -match '^SM-G930')

    if (-not $deviceOk -and -not $modelOk) {
        Write-Bad ("이 폰은 Galaxy S7 (SM-G930* / herolte)이 아닙니다. model='" + $model + "', device='" + $device + "'")
        Write-Bad '다른 기기에 herolte용 TWRP/ROM을 올리면 벽돌이 됩니다. 즉시 중단합니다.'
        exit 1
    }
    if ($deviceOk -and -not $modelOk) {
        if ($isTwrp) {
            Write-Warn ("TWRP에서 모델명이 SM-G930*로 읽히지 않았습니다(model='" + $model + "'). device=herolte 이므로 계속합니다.")
        } else {
            Write-Bad ("모델이 SM-G930*가 아닙니다: '" + $model + "'. 즉시 중단합니다.")
            exit 1
        }
    }
    if (-not $deviceOk -and $modelOk) {
        Write-Warn ("ro.product.device 가 herolte가 아닙니다: '" + $device + "'")
        if (-not (Read-YesNo -Prompt '  그래도 계속할까요? (다른 기기용 ROM일 수 있습니다)' -Default $false)) { Stop-UserAbort }
    }

    $Script:Model = $model
    $Script:DeviceCode = $device
    $Script:AndroidRel = $rel
    $Script:TwrpVersion = $twrpV
    $Script:LineageVer = $lineageV

    if ($isTwrp) {
        $Script:DeviceMode = 'twrp'
        $tLabel = $twrpV
        if (-not $tLabel) { $tLabel = '버전 미표시' }
        Write-Ok ('기기 확인됨: ' + $model + ' / ' + $device + '  (TWRP ' + $tLabel + ')')
        break
    }

    Write-Ok ('기기 확인됨: ' + $model + ' / ' + $device + ' / Android ' + $rel)

    if ($lineageV -ne '') {
        Write-Ok ('이미 LineageOS가 설치되어 있습니다: ' + $lineageV + ' (Android ' + $rel + ')')
        if (-not (Read-YesNo -Prompt '  설치를 처음부터 다시 진행할까요? (아니면 지금 상태로 종료)' -Default $false)) {
            Write-Host '  종료합니다. 지금 상태 그대로 유지됩니다.' -ForegroundColor Green
            exit 0
        }
        Write-Note '처음부터 다시 설치합니다.'
    }
    $Script:DeviceMode = 'android'
    break
}

# ---------------------------------------------------------------------------
if ($Script:DeviceMode -eq 'twrp') {
    Write-Step '4/10' '사전 백업 - TWRP 상태라 건너뜀'
    Write-Note '폰이 이미 TWRP(복구 모드)에 있어 Android 백업(adb pull / Smart Switch)을 실행할 수 없습니다.'
    Write-Note '아직 데이터를 지우지 않았다면 TWRP의 [Backup]을 쓰거나, 폰을 정상 부팅한 뒤 run.bat을 다시 실행해 백업하세요.'
    Wait-Continue '  계속하려면 Enter / 종료 Q'
} else {
    Write-Step '4/10' '사전 백업 (초기화 전에 폰 데이터 빼두기) - 기본 실행, 원하면 건너뛸 수 있음'
    Write-Host '  ※ 이 스크립트의 백업은 [사진/문서 등 /sdcard 폴더 복사 + 설치된 앱 목록] 수준입니다.' -ForegroundColor Yellow
    Write-Host '  ※ 연락처/문자/카카오톡 대화/앱 설정/인증서는 여기 포함되지 않습니다. 반드시 따로 백업하세요!' -ForegroundColor Yellow
    Write-Host '     - Samsung Smart Switch (PC 버전) 백업 또는 삼성 계정 백업: 설정 > 계정 및 백업'
    Write-Host '     - 카카오톡: 더보기 > 설정 > 채팅 > 채팅 백업 (또는 대화방 메뉴 > 대화 백업)'
    Write-Host '     - 연락처/캘린더: 구글/삼성 계정 동기화가 켜져 있는지 확인'
    Write-Host ''
    if (Read-YesNo -Prompt '  지금 사전 백업을 실행할까요?' -Default $true) {
        Invoke-DeviceBackup
    } else {
        Write-Warn '사전 백업을 건너뜁니다. 초기화하면 폰 안의 데이터는 되돌릴 수 없습니다.'
        if (-not (Read-YesNo -Prompt '  정말 백업 없이 계속할까요?' -Default $false)) { Stop-UserAbort }
    }
}

# ---------------------------------------------------------------------------
Write-Step '5/10' '최종 안전 확인 - 되돌릴 수 없습니다'
Write-Host '  아래 내용을 반드시 읽고, 동의하면 대문자로 YES 를 직접 입력하세요.' -ForegroundColor Yellow
Write-Host '  1) 폰의 모든 데이터(사진/연락처/앱/메시지)가 삭제됩니다. (전체 초기화)'
Write-Host '  2) Knox 플래그가 영구히 올라갑니다(0x1): 삼성페이/삼성패스/보안폴더/일부 은행·인증 앱 영구 사용 불가.'
Write-Host '  3) 삼성 공식 업데이트(OTA)를 받을 수 없습니다. 순정 복구를 해도 Knox는 되돌릴 수 없습니다.'
Write-Host '  4) LineageOS 17.1/18.1 herolte는 비공식 빌드입니다. 카메라/통화/블루투스 등 일부 기능에 문제가 있을 수 있습니다.'
Write-Host '  5) 잘못된 파일을 올리면 벽돌(부팅 불가)이 될 수 있습니다. 복구하려면 순정 펌웨어(Odin)가 필요합니다.'
Write-Host '  6) 백업해 둔 것 외의 데이터는 복구할 수 없습니다.'
Write-Host ''
$answer = Read-Choice '  계속하려면 YES 를 입력하고 Enter (취소: 그냥 Enter)'
if ($answer -cne 'YES') {
    Write-Host '  취소했습니다. 아무 것도 변경하지 않았습니다.' -ForegroundColor Yellow
    exit 0
}
Write-Ok '안전 확인 통과 - 설치를 진행합니다.'

# ---------------------------------------------------------------------------
if ($Script:DeviceMode -eq 'twrp') {
    Write-Step '6/10' 'TWRP 설치 - 이미 TWRP 상태라 건너뜀'
} else {
    Write-Step '6/10' 'TWRP 설치 - Odin으로 TWRP .tar 플래싱'
    Write-Host '  지금 폰은 정상 안드로이드로 켜져 있습니다. 아래 순서대로 하세요.' -ForegroundColor White
    Write-Host ''
    Write-Host '  (1) 폰: 개발자 옵션에서 [OEM 잠금 해제] + [USB 디버깅] 켜기' -ForegroundColor White
    Write-Host '      - 설정 > 휴대전화 정보 > 소프트웨어 정보 > [빌드 번호] 7번 탭 -> 개발자 옵션 표시'
    Write-Host '      - 설정 > 개발자 옵션 > [OEM 잠금 해제] ON (경고창 동의), [USB 디버깅] ON'
    Write-Host '      - OEM 잠금 해제를 켠 뒤 폰을 한 번 재부팅하세요. (기기에 따라 초기화가 진행될 수 있음)'
    Write-Host ''
    Write-Host '  (2) 폰 전원 OFF -> 다운로드 모드: [볼륨↓ + 홈 + 전원] 동시에 -> 경고 화면에서 [볼륨↑]' -ForegroundColor White
    Write-Host '      - 다운로드 모드 화면 상단에서 [OEM LOCK : OFF] 인지 꼭 확인!'
    Write-Host '      - [OEM LOCK : ON] 또는 [RMM STATE : Prenormal] 이면 중단하고 README 문제해결을 보세요.'
    Write-Host '      - 그 상태에서 USB 케이블을 PC에 연결'
    Write-Host ''
    Write-Host '  (3) Odin 실행 (관리자 권한) -> [Options] 탭에서 [Auto Reboot] 체크 해제 (필수!)' -ForegroundColor White
    Write-Host '      - [AP] 버튼 -> TWRP tar 선택:'
    Write-Host ('        ' + $Script:TwrpTar.FullName) -ForegroundColor Cyan
    Write-Host '      - [BL] [CP] [CSC] [USERDATA] 는 비워 두세요 (AP 칸에만 TWRP tar).'
    Write-Host '      - 케이블 연결 후 COM 포트가 파란색으로 뜨면 [Start] -> [PASS!] 확인'
    Write-Host ''
    Write-Host '  (4) PASS 즉시 TWRP로 재부팅 (순정 리커버리로 덮어쓰기 방지)' -ForegroundColor White
    Write-Host '      - 케이블 분리 -> [볼륨↓ + 홈 + 전원] 길게 눌러 다운로드 모드 종료 (화면 꺼짐)'
    Write-Host '      - 화면이 꺼지는 순간 [볼륨↑ + 홈 + 전원] 길게 -> TWRP 진입'
    Write-Host '      - TWRP 첫 화면 [Keep System Read only?] -> [Swipe to Allow Modifications]'
    Write-Host ''

    if ($Script:OdinExe) {
        Write-Note ('Odin 파일: ' + $Script:OdinExe)
        if (Read-YesNo -Prompt '  지금 Odin을 관리자 권한으로 실행할까요?' -Default $true) {
            try {
                Start-Process -FilePath $Script:OdinExe -WorkingDirectory (Split-Path -Parent $Script:OdinExe) -Verb RunAs -ErrorAction Stop
                Write-Ok 'Odin 창을 열었습니다. (UAC 창이 뜨면 [예])'
            } catch {
                Write-Warn ('Odin 자동 실행 실패: ' + $_.Exception.Message)
                Write-Note '파일 탐색기에서 Odin을 직접 [마우스 오른쪽 > 관리자 권한으로 실행] 하세요.'
            }
        }
    } else {
        Write-Warn 'Odin을 찾지 못했습니다. 직접 받아 실행하세요:'
        Write-Link 'Odin3 (XDA)' $Script:Urls.Odin
    }

    Write-Host ''
    Write-Host '  TWRP 화면이 보이면 Enter를 누르세요. adb로 TWRP 연결을 자동 확인합니다.'
    Wait-Continue '  TWRP 화면에서 Enter / 종료 Q'

    $twrpFound = $false
    while (-not $twrpFound) {
        $seenOther = $false
        for ($i = 0; $i -lt 10; $i++) {
            $devs = @(Get-AdbDeviceList)
            $cand = $devs | Where-Object { $_.State -eq 'recovery' -or $_.State -eq 'device' } | Select-Object -First 1
            if ($cand) {
                $Script:Serial = $cand.Serial
                $tv = Get-DeviceProp 'ro.twrp.version'
                $tb = Get-DeviceProp 'ro.twrp.boot'
                if ($cand.State -eq 'recovery' -or $tv -ne '' -or $tb -eq '1') {
                    $tLabel = $tv
                    if (-not $tLabel) { $tLabel = '버전 미표시' }
                    Write-Ok ('TWRP 연결 확인됨: ' + $cand.Serial + ' (TWRP ' + $tLabel + ')')
                    $Script:TwrpVersion = $tv
                    $Script:DeviceMode = 'twrp'
                    $twrpFound = $true
                    break
                } elseif ($cand.State -eq 'device') {
                    $seenOther = $true
                }
            }
            Start-Sleep -Seconds 3
        }
        if ($twrpFound) { break }
        if ($seenOther) {
            Write-Warn '기기는 잡히지만 TWRP가 아니라 안드로이드로 부팅된 것 같습니다.'
            Write-Note 'PASS 직후 [볼륨↑ + 홈 + 전원] 타이밍을 다시 시도하세요. (TWRP가 순정 리커버리로 덮였을 수 있습니다)'
        } else {
            Write-Warn 'TWRP(adb)를 찾지 못했습니다.'
            Write-Note '확인: TWRP 화면이 켜져 있는지 / 케이블이 연결됐는지 / 장치 관리자에 ADB 기기가 보이는지'
        }
        $act = Read-Choice '  TWRP 화면에서 [R] 다시 확인(Enter) / [Q] 종료'
        if ($act -ieq 'q') { Stop-UserAbort }
    }
}

# ---------------------------------------------------------------------------
Write-Step '7/10' 'TWRP에서 초기화 (Wipe) - 화면을 직접 터치합니다'
Write-Host '  1) TWRP 홈 > [Wipe] > [Format Data] > "yes" 입력 > 확인 (암호화 해제 - 필수!)' -ForegroundColor White
Write-Host '  2) TWRP 홈 > [Wipe] > [Advanced Wipe] > 아래 5개 체크 > [Swipe to Wipe]' -ForegroundColor White
Write-Host '        [System] [Vendor] [Data] [Cache] [Dalvik/ART Cache]'
Write-Host '     ※ [Internal Storage] [Micro SDCard] [USB-OTG] 는 체크하지 마세요! (ZIP을 넣을 공간)'
Write-Host '  3) 끝나면 홈으로 돌아옵니다.'
Write-Host ''
Write-Host '  ※ "Failed to mount /data" / 비밀번호 입력 창이 나오면 Format Data가 안 된 것입니다 - 1)부터 다시.'
Write-Host ''
Wait-Continue '  Wipe를 마쳤으면 Enter / 종료 Q'

$devReady = $false
while (-not $devReady) {
    for ($i = 0; $i -lt 10; $i++) {
        $devs = @(Get-AdbDeviceList)
        $cand = $devs | Where-Object { $_.State -eq 'device' -or $_.State -eq 'recovery' } | Select-Object -First 1
        if ($cand) { $Script:Serial = $cand.Serial; $devReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if ($devReady) { break }
    Write-Warn 'adb 기기가 보이지 않습니다. (Format Data 직후 잠시 끊길 수 있음) 케이블을 확인하고 Enter를 누르세요.'
    $act = Read-Choice '  [R] 다시 확인(Enter) / [Q] 종료'
    if ($act -ieq 'q') { Stop-UserAbort }
}
Write-Ok 'adb 연결 확인'

# ---------------------------------------------------------------------------
Write-Step '8/10' 'ZIP 파일을 폰으로 전송 (자동)'
$lMb = [math]::Round($Script:LineageZip.Length / $Script:BytesPerMB, 1)
Write-Host '  보낼 파일:'
Write-Host ('    LineageOS : ' + $Script:LineageZip.Name + '  (' + $lMb + ' MB)')
if ($Script:GappsZip) {
    $gMb = [math]::Round($Script:GappsZip.Length / $Script:BytesPerMB, 1)
    Write-Host ('    GApps     : ' + $Script:GappsZip.Name + '  (' + $gMb + ' MB)')
} else {
    Write-Host '    GApps     : 없음 (Google 앱 없이 LineageOS만 설치)'
}
Write-Host ''
Write-Host '  전송 방법을 선택하세요:'
Write-Host '   [1] adb push (추천, 기본) - TWRP 메인 화면에서 /sdcard/ 로 복사 -> 다음 단계에서 TWRP Install로 설치'
Write-Host '   [2] adb sideload - TWRP [Advanced > ADB Sideload] 와 함께 바로 설치까지 진행'
$method = Read-Choice '  선택 [1/2] (Enter = 1)'
if ($method -ieq 'q') { Stop-UserAbort }
if ($method -ne '1' -and $method -ne '2') { $method = '1' }

$targets = @($Script:LineageZip)
if ($Script:GappsZip) { $targets += $Script:GappsZip }

if ($method -eq '1') {
    $allPushed = $false
    while (-not $allPushed) {
        $allPushed = $true
        foreach ($f in $targets) {
            Write-Host ''
            Write-Host ('  adb push: ' + $f.Name) -ForegroundColor Cyan
            $rc = Invoke-AdbLive -AdbArgs @('-s', $Script:Serial, 'push', $f.FullName, '/sdcard/')
            if ($rc -ne 0) {
                Write-Bad ('push 실패 (exit ' + $rc + '): ' + $f.Name)
                $allPushed = $false
                continue
            }
            $remote = '/sdcard/' + $f.Name
            $sizeRes = Invoke-Adb -AdbArgs @('-s', $Script:Serial, 'shell', ('wc -c "' + $remote + '"')) -TimeoutSec 120
            $remoteLen = [int64](-1)
            if ($sizeRes.ExitCode -eq 0 -and $sizeRes.StdOut) {
                $tok = @($sizeRes.StdOut.Trim() -split '\s+')[0]
                $tmpLen = [int64]0
                if ([int64]::TryParse($tok, [ref]$tmpLen)) { $remoteLen = $tmpLen }
            }
            if ($remoteLen -eq $f.Length) {
                Write-Ok ('전송 확인: ' + $f.Name + ' (' + $f.Length + ' bytes 일치)')
            } else {
                Write-Warn ('크기 불일치: 로컬 ' + $f.Length + ' / 폰 ' + $remoteLen + ' - 다시 보내야 합니다.')
                $allPushed = $false
            }
            $shaRes = Invoke-Adb -AdbArgs @('-s', $Script:Serial, 'shell', ('sha256sum "' + $remote + '"')) -TimeoutSec 180
            if ($shaRes.ExitCode -eq 0 -and $shaRes.StdOut -match '^([0-9a-fA-F]{64})') {
                $remoteHash = $Matches[1].ToLower()
                $localHash = (Get-FileHash -LiteralPath $f.FullName -Algorithm SHA256).Hash.ToLower()
                if ($remoteHash -eq $localHash) {
                    Write-Ok 'SHA256 일치'
                } else {
                    Write-Warn 'SHA256 불일치 - 다시 전송해야 합니다.'
                    $allPushed = $false
                }
            } else {
                Write-Dim 'TWRP에 sha256sum이 없어 해시 비교는 건너뜀 (크기로만 확인)'
            }
        }
        if (-not $allPushed) {
            Write-Host ''
            $again = Read-Choice '  [R] 전송 다시 시도 / [Q] 종료'
            if ($again -ieq 'q') { Stop-UserAbort }
            $foundDev = $false
            for ($i = 0; $i -lt 10; $i++) {
                $devs = @(Get-AdbDeviceList)
                $cd = $devs | Where-Object { $_.State -eq 'device' -or $_.State -eq 'recovery' } | Select-Object -First 1
                if ($cd) { $Script:Serial = $cd.Serial; $foundDev = $true; break }
                Start-Sleep -Seconds 2
            }
            if (-not $foundDev) { Write-Warn 'adb 기기가 보이지 않습니다. 케이블을 확인하세요.' }
        }
    }
    Write-Ok '전송 완료. 다음 단계에서 TWRP Install로 설치합니다.'
} else {
    foreach ($f in $targets) {
        Write-Host ''
        Write-Host '  [ADB Sideload] TWRP 화면: [Advanced] > [ADB Sideload] > Swipe to Start Sideload' -ForegroundColor White
        Write-Host ('  대상 ZIP: ' + $f.Name)
        Write-Host '  (첫 화면의 [Wipe Dalvik/Art Cache] 는 체크 해제해도 됩니다)'
        Wait-Continue '  TWRP에서 스와이프한 뒤 Enter / 종료 Q'
        Write-Host '  adb sideload 실행 중... (최대 15분, 끊지 마세요)' -ForegroundColor Cyan
        $rc = Invoke-AdbLive -AdbArgs @('-s', $Script:Serial, 'sideload', $f.FullName)
        if ($rc -ne 0) {
            Write-Bad ('sideload 실패 (exit ' + $rc + '): ' + $f.Name)
            Write-Note 'TWRP 화면의 오류를 확인하고, TWRP 메인으로 돌아가 다시 시도하세요.'
            Wait-Continue '  계속하려면 Enter / 종료 Q'
        } else {
            Write-Ok ('sideload 완료: ' + $f.Name)
            $Script:Sideloaded = $true
        }
        $okBack = $false
        for ($i = 0; $i -lt 10; $i++) {
            $devs = @(Get-AdbDeviceList)
            $cd = $devs | Where-Object { $_.State -eq 'device' -or $_.State -eq 'recovery' -or $_.State -eq 'sideload' } | Select-Object -First 1
            if ($cd) { $Script:Serial = $cd.Serial; $okBack = $true; break }
            Start-Sleep -Seconds 2
        }
        if (-not $okBack) { Write-Warn 'adb 기기가 보이지 않습니다 - TWRP 화면을 확인하세요.' }
    }
}

# ---------------------------------------------------------------------------
if ($Script:Sideloaded) {
    Write-Step '9/10' 'ZIP 설치 - adb sideload로 이미 설치 완료'
    Write-Host '  adb sideload로 LineageOS(와 GApps) 설치가 끝났습니다.'
    Write-Host '  TWRP에서 [Back] -> [Reboot] -> [System] 을 누르세요.'
    Write-Host '  ([Install TWRP app?] 같은 질문이 나오면 [Do Not Install] 선택)'
    Wait-Continue '  Reboot > System을 눌렀으면 Enter / 종료 Q'
} else {
    Write-Step '9/10' 'TWRP에서 ZIP 설치 (순서 중요!) - 화면을 직접 터치합니다'
    Write-Host '  1) TWRP 홈 > [Install] > /sdcard > 아래 ZIP 선택 > [Swipe to confirm Flash]' -ForegroundColor White
    Write-Host ('       ' + $Script:LineageZip.Name) -ForegroundColor Cyan
    if ($Script:GappsZip) {
        Write-Host '  2) 바로 이어서 GApps 설치 (재부팅 전에!):' -ForegroundColor White
        Write-Host ('       [Install] > ' + $Script:GappsZip.Name + ' > [Swipe to confirm Flash]') -ForegroundColor Cyan
        Write-Host '     ※ LineageOS를 한 번이라도 부팅한 뒤에 GApps를 올리면 부팅 불가/충돌이 납니다 - 순서 꼭 지키세요.'
        Write-Host '     ※ 팁: 1)의 Install 화면에서 [Add more Zips]로 GApps를 미리 추가해 한 번에 플래시해도 됩니다.'
    } else {
        Write-Host '  2) GApps 없음 - 건너뜀 (Google 앱 없이 LineageOS만 사용)'
    }
    Write-Host '  3) [Back] > [Reboot] > [System]'
    Write-Host '     - [Install TWRP app?] 질문이 나오면 [Do Not Install] 선택'
    Write-Host '     - [No OS installed!] 경고가 나오면 설치가 실패한 것입니다: 8단계 전송부터 다시 확인'
    Write-Host '  4) 첫 부팅은 5~15분 걸립니다. 검은 화면이어도 전원을 끄지 말고 기다리세요.' -ForegroundColor Yellow
    Wait-Continue '  Reboot > System을 눌렀으면 Enter / 종료 Q'
}

# ---------------------------------------------------------------------------
Write-Step '10/10' '첫 부팅 후 설치 검증 (자동)'
Write-Host '  폰이 새 LineageOS로 부팅될 때까지 기다립니다. (최대 15분)'
Write-Host '  - 부팅 후 USB 디버깅을 다시 켜야 adb로 검증됩니다:'
Write-Host '    설정 > 휴대전화 정보 > 빌드 번호 7번 탭 -> 개발자 옵션 > [USB 디버깅] ON'
Write-Host '  - 폰 화면에 [USB 디버깅 허용] 창이 뜨면 [허용]을 누르세요.'
Write-Host '  - 기다리는 동안 창을 닫지 마세요. (Ctrl+C 로 중단 가능)'
Write-Host ''

$verified = $false
$failReason = 'timeout'
$deadline = (Get-Date).AddMinutes(15)
$lastNote = Get-Date
while ((Get-Date) -lt $deadline) {
    $devs = @(Get-AdbDeviceList)
    $cd = $devs | Where-Object { $_.State -eq 'device' -or $_.State -eq 'unauthorized' } | Select-Object -First 1
    if ($cd -and $cd.State -eq 'unauthorized') {
        Write-Warn '폰 화면의 [USB 디버깅 허용] 창에서 [허용]을 누르세요.'
        Start-Sleep -Seconds 5
        continue
    }
    if ($cd -and $cd.State -eq 'device') {
        $Script:Serial = $cd.Serial
        $rel2 = Get-DeviceProp 'ro.build.version.release'
        $dev2 = Get-DeviceProp 'ro.product.device'
        $mod2 = Get-DeviceProp 'ro.product.model'
        $lin2 = Get-DeviceProp 'ro.lineage.version'
        if (-not $lin2) { $lin2 = Get-DeviceProp 'ro.lineage.build.version' }
        if (-not $lin2) { $lin2 = Get-DeviceProp 'ro.cm.version' }
        if ([string]::IsNullOrWhiteSpace($rel2) -and [string]::IsNullOrWhiteSpace($dev2)) {
            # 아직 부팅 중
        } elseif ($rel2 -match '^8\.') {
            Write-Warn ('아직 순정 Android ' + $rel2 + ' 로 부팅된 것 같습니다. (모델 ' + $mod2 + ')')
            Write-Note 'TWRP 설치(6단계)와 Install(9단계)이 성공했는지 확인하세요.'
            $failReason = 'oreo'
            break
        } elseif (($rel2 -match '^1[0-9]') -and ($dev2 -eq 'herolte' -or $dev2 -eq '')) {
            Write-Host ''
            Write-Ok 'LineageOS 설치 확인!'
            Write-Host ('    Android 버전 (ro.build.version.release) : ' + $rel2)
            if ($lin2) { Write-Host ('    LineageOS 버전                            : ' + $lin2) }
            Write-Host ('    기기 (ro.product.device)                 : ' + $dev2)
            Write-Host ('    모델 (ro.product.model)                  : ' + $mod2)
            $Script:AndroidRel = $rel2
            $Script:LineageVer = $lin2
            $verified = $true
            break
        } else {
            Write-Note ('기기는 연결됐지만 아직 새 시스템이 아닙니다 (Android ' + $rel2 + ', device ' + $dev2 + '). 계속 기다립니다...')
        }
    }
    if (((Get-Date) - $lastNote).TotalSeconds -ge 30) {
        $remain = [int][math]::Ceiling(($deadline - (Get-Date)).TotalMinutes)
        Write-Dim ('  ... 대기 중 (남은 시간 약 ' + $remain + '분)')
        $lastNote = Get-Date
    }
    Start-Sleep -Seconds 5
}

if ($verified) {
    Write-Head '설치 확인 완료 - 다음 체크리스트'
    Write-Host '  - [ ] Wi-Fi 연결, (GApps 설치 시) 구글 계정 로그인'
    Write-Host '  - [ ] 설정 > 휴대전화 정보 > LineageOS 버전 / Android 10 또는 11 확인'
    Write-Host '  - [ ] 설정 > 개발자 옵션 > [USB 디버깅] 켜기 (PC와 adb 연결용)'
    Write-Host ('  - [ ] MacBLE APK 설치: ' + $Script:Urls.Releases)
    Write-Host '  - [ ] 앱 실행 후 권한: Android 11(LineageOS 18.1)은 [위치(GPS)]를 켜야 BLE 스캔이 됩니다'
    Write-Host '  - [ ] Bluetooth HID 키보드 동작 테스트 (이 작업의 목표!)'
    Write-Host '  - [ ] 상태가 괜찮으면 TWRP > [Backup] 으로 시스템 백업 한 번 떠 두기'
    Write-Host ''
    Write-Host '  나중에 다시 확인하는 명령:'
    Write-Host ('    "' + $Script:AdbPath + '" devices')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.build.version.release')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.lineage.version')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.product.device')
    Write-Host ''
    Write-Host '  끝. 수고하셨습니다!' -ForegroundColor Green
} else {
    if ($failReason -eq 'oreo') {
        Write-Warn '아직 순정 Android 8.0 으로 부팅되어 있습니다 - LineageOS 설치가 완료되지 않았습니다.'
        Write-Note 'TWRP가 살아 있으면: TWRP > Wipe > Format Data > 8단계 전송/9단계 Install 다시 진행'
    } else {
        Write-Warn '15분 안에 새 시스템의 adb 연결을 확인하지 못했습니다.'
    }
    Write-Host '  직접 확인할 명령 (폰에서 USB 디버깅을 켠 뒤 PC에서 실행):'
    Write-Host ('    "' + $Script:AdbPath + '" devices')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.build.version.release')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.lineage.version')
    Write-Host ('    "' + $Script:AdbPath + '" shell getprop ro.product.device')
    Write-Host '  - 첫 부팅이 15분 이상 걸릴 수도 있습니다. 폰 화면을 확인하세요.'
    Write-Host '  - TWRP로 다시 떨어지면: TWRP > Wipe > Format Data 후 8단계부터 다시'
    Write-Host '  - 문제가 계속되면 README 문제해결을 보세요.'
}
exit 0
