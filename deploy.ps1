<#
.SYNOPSIS
  SafeDriveCarSender 배포: git 커밋·푸시 → (GitHub 릴리스에 dist 의 ZIP 2개 올리기)

.EXAMPLE
  .\deploy.ps1                          # 바뀐 파일을 커밋하고 푸시
  .\deploy.ps1 -Message "로그 수정"      # 커밋 메시지 지정
  .\deploy.ps1 -Release                 # 푸시한 뒤 릴리스(v버전)에 ZIP 업로드
  .\deploy.ps1 -NoPush                  # 커밋까지만

.NOTES
  - 커밋 작성자는 이 저장소에만 Skystory <skystory@users.noreply.github.com> 로 고정한다. (회사 계정 노출 방지)
  - 릴리스는 GitHub CLI(gh) 가 필요하다: winget install GitHub.cli → gh auth login
  - 빌드는 하지 않는다. dist 에 있는 현재 버전의 ZIP 을 그대로 올린다.
#>
[CmdletBinding()]
param(
    # 커밋 메시지. 없으면 "SafeDriveCarSender {버전}"
    [string]$Message,

    # GitHub 릴리스(v{버전})를 만들고 ZIP 을 올린다. 같은 버전 릴리스가 있으면 ZIP 만 바꾼다.
    [switch]$Release,

    # 커밋까지만 하고 푸시·릴리스는 하지 않는다
    [switch]$NoPush
)

# 외부 명령(git·gh)은 종료 코드로 성공 여부를 판단한다.
# (Windows PowerShell 5.1 은 "Stop" 이면 git 이 stderr 로 쓰는 진행 메시지까지 오류로 보고 멈춤)
$ErrorActionPreference = "Continue"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

# ------------------------------------------------------------- 설정
$ProjectDir      = $PSScriptRoot
$ProjectName     = "SafeDriveCarSender"
$GitBranch       = "main"
$GitHubRepo      = "skystory/SafeDriveCarSender"
$GitRemoteUrl    = "https://github.com/$GitHubRepo.git"
$CommitUserName  = "Skystory"
$CommitUserEmail = "skystory@users.noreply.github.com"
$MetadataFile    = Join-Path $ProjectDir "package/NEMESIS.data"
$ManifestFile    = Join-Path $ProjectDir "app/AndroidManifest.xml"

# 저장소에 절대 올라가면 안 되는 파일 (.gitignore 가 빠지거나 바뀌었을 때 대비)
$ForbiddenFilePatterns = @("*.keystore", "*.jks", "*.apk", "*.zip")

# ------------------------------------------------------------- 공통 함수
function Write-Step([string]$Text)  { Write-Host "`n▶ $Text" -ForegroundColor Cyan }
function Write-Ok([string]$Text)    { Write-Host "  ✔ $Text" -ForegroundColor Green }
function Write-Note([string]$Text)  { Write-Host "  · $Text" -ForegroundColor Gray }
function Stop-Deploy([string]$Text) { Write-Host "`n✖ $Text" -ForegroundColor Red; exit 1 }

function Invoke-Git {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$GitArguments)
    $gitOutput = & git -C $ProjectDir @GitArguments 2>&1
    if ($LASTEXITCODE -ne 0) { Stop-Deploy "git $($GitArguments -join ' ') 실패`n$($gitOutput -join "`n")" }
    return $gitOutput
}

function Read-FileValue([string]$FilePath, [string]$ValuePattern, [string]$ValueName) {
    $valueMatch = [regex]::Match((Get-Content $FilePath -Raw -Encoding UTF8), $ValuePattern)
    if (-not $valueMatch.Success) { Stop-Deploy "$FilePath 에서 $ValueName 을(를) 찾지 못했습니다" }
    return $valueMatch.Groups[1].Value.Trim()
}

# 한글이 깨지지 않도록 BOM 없는 UTF-8 임시 파일로 전달한다
function New-TextFile([string]$FileName, [string]$Text) {
    $textFilePath = Join-Path ([System.IO.Path]::GetTempPath()) $FileName
    [System.IO.File]::WriteAllText($textFilePath, $Text, (New-Object System.Text.UTF8Encoding($false)))
    return $textFilePath
}

# ------------------------------------------------------------- 0. 사전 확인
Write-Step "사전 확인"
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Stop-Deploy "git 이 설치되어 있지 않습니다 (winget install Git.Git)" }

$packageVersion  = Read-FileValue $MetadataFile '(?m)^package-version=(.+)$' "package-version"
$manifestVersion = Read-FileValue $ManifestFile 'android:versionName="([^"]+)"' "versionName"
if ($packageVersion -ne $manifestVersion) {
    Stop-Deploy "버전이 서로 다릅니다: NEMESIS.data $packageVersion, AndroidManifest.xml $manifestVersion"
}
Write-Ok "버전 $packageVersion"

$releaseTag   = "v$packageVersion"
$releaseFiles = @("nemesis", "usb") | ForEach-Object { Join-Path $ProjectDir "dist/$ProjectName-$packageVersion-$_.zip" }
if ($Release -and -not $NoPush) {
    $missingReleaseFiles = $releaseFiles | Where-Object { -not (Test-Path $_) }
    if ($missingReleaseFiles) { Stop-Deploy "릴리스에 올릴 파일이 없습니다:`n  $($missingReleaseFiles -join "`n  ")" }
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
        Stop-Deploy "릴리스에는 GitHub CLI 가 필요합니다: winget install GitHub.cli → gh auth login"
    }
    & gh auth status 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { Stop-Deploy "GitHub CLI 로그인이 필요합니다: gh auth login" }
}

if (-not (Test-Path (Join-Path $ProjectDir ".git"))) {
    Write-Note "git 저장소가 없어 새로 만듭니다"
    Invoke-Git init -b $GitBranch | Out-Null
}
Invoke-Git config --local user.name $CommitUserName | Out-Null
Invoke-Git config --local user.email $CommitUserEmail | Out-Null
Write-Ok "커밋 작성자: $CommitUserName <$CommitUserEmail>"

$remoteUrl = & git -C $ProjectDir remote get-url origin 2>$null
if (-not $remoteUrl) {
    Invoke-Git remote add origin $GitRemoteUrl | Out-Null
    $remoteUrl = $GitRemoteUrl
}
Write-Ok "원격 저장소: $remoteUrl"

$currentBranch = & git -C $ProjectDir symbolic-ref --short HEAD 2>$null
if ($currentBranch -ne $GitBranch) { Stop-Deploy "현재 브랜치가 '$currentBranch' 입니다. '$GitBranch' 에서 실행해 주세요" }

# 이 PC 에 아직 커밋이 없는데 GitHub 에는 있으면 그 뒤에 이어서 커밋한다 (PC 의 파일은 바뀌지 않음)
& git -C $ProjectDir rev-parse --verify --quiet HEAD 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0 -and -not $NoPush) {
    $remoteBranch = Invoke-Git ls-remote --heads origin $GitBranch
    if ($remoteBranch) {
        Invoke-Git fetch --quiet origin $GitBranch | Out-Null
        Invoke-Git reset --quiet FETCH_HEAD | Out-Null
        Write-Note "GitHub 에 있는 커밋 뒤에 이어서 올립니다"
    }
}

# ------------------------------------------------------------- 1. 커밋
Write-Step "커밋"
Invoke-Git add -A | Out-Null
$stagedFiles = @(Invoke-Git diff --cached --name-only --diff-filter=d | Where-Object { $_ })
$changedFiles = @(Invoke-Git diff --cached --name-only | Where-Object { $_ })
$forbiddenStagedFiles = $stagedFiles | Where-Object {
    $stagedFileName = Split-Path $_ -Leaf
    $ForbiddenFilePatterns | Where-Object { $stagedFileName -like $_ }
}
if ($forbiddenStagedFiles) {
    Invoke-Git reset -q | Out-Null
    Stop-Deploy "올리면 안 되는 파일이 있어 중단했습니다 (.gitignore 확인):`n  $($forbiddenStagedFiles -join "`n  ")"
}

if ($changedFiles.Count -eq 0) {
    Write-Note "바뀐 파일이 없어 커밋하지 않습니다"
} else {
    $changedFiles | ForEach-Object { Write-Note $_ }
    $commitMessage = if ($Message) { $Message } else { "$ProjectName $packageVersion" }
    $commitMessageFile = New-TextFile "safedrivecarsender_commit.txt" $commitMessage
    Invoke-Git commit -q -F $commitMessageFile | Out-Null
    Remove-Item $commitMessageFile -ErrorAction SilentlyContinue
    Write-Ok "파일 $($changedFiles.Count)개 커밋: $commitMessage"
}
if ($NoPush) {
    Write-Host "`n완료 (푸시는 하지 않았습니다)" -ForegroundColor Green
    exit 0
}

# ------------------------------------------------------------- 2. 푸시
Write-Step "푸시"
& git -C $ProjectDir push -u origin $GitBranch 2>&1 | ForEach-Object { Write-Note "$_" }
if ($LASTEXITCODE -ne 0) {
    Stop-Deploy ("푸시하지 못했습니다. 위 메시지를 확인해 주세요`n" +
                 "  GitHub 에 더 최신 커밋이 있으면: git pull --rebase origin $GitBranch 뒤에 다시 실행")
}
Write-Ok "https://github.com/$GitHubRepo"

# ------------------------------------------------------------- 3. GitHub 릴리스
if ($Release) {
    Write-Step "GitHub 릴리스 $releaseTag"
    & gh release view $releaseTag --repo $GitHubRepo 2>&1 | Out-Null
    if ($LASTEXITCODE -eq 0) {
        & gh release upload $releaseTag @releaseFiles --repo $GitHubRepo --clobber
    } else {
        $changeLog = Read-FileValue $MetadataFile '(?m)^changelog="(.*)"' "changelog"
        $releaseNotesFile = New-TextFile "safedrivecarsender_release.md" $changeLog
        & gh release create $releaseTag @releaseFiles --repo $GitHubRepo --target $GitBranch `
            --title "$ProjectName $packageVersion" --notes-file $releaseNotesFile
    }
    if ($LASTEXITCODE -ne 0) { Stop-Deploy "릴리스에 올리지 못했습니다" }
    Write-Ok "https://github.com/$GitHubRepo/releases/tag/$releaseTag"
}

Write-Host "`n배포 완료" -ForegroundColor Green
