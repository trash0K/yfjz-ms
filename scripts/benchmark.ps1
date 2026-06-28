param(
    [string]$Jar = "target/cdc-dedup-store-1.0.0.jar",
    [string]$WorkDir = "bench-work",
    [int64]$SizeBytes = 1GB,
    [int]$ModifyBytes = 100
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null
$repo = Join-Path $WorkDir ".cdc-store"
$v1 = Join-Path $WorkDir "large-v1.bin"
$v2 = Join-Path $WorkDir "large-v2.bin"

if (!(Test-Path $Jar)) {
    mvn -q package
}

Write-Host "Generating $SizeBytes bytes..."
$fs = [System.IO.File]::Open($v1, [System.IO.FileMode]::Create, [System.IO.FileAccess]::Write)
$buffer = New-Object byte[] (1024 * 1024)
$rng = [System.Random]::new(42)
$written = [int64]0
while ($written -lt $SizeBytes) {
    $rng.NextBytes($buffer)
    $n = [Math]::Min($buffer.Length, $SizeBytes - $written)
    $fs.Write($buffer, 0, $n)
    $written += $n
}
$fs.Close()
Copy-Item $v1 $v2 -Force

Write-Host "Modifying $ModifyBytes bytes in the middle..."
$fs = [System.IO.File]::Open($v2, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
$fs.Seek([int64]($SizeBytes / 2), [System.IO.SeekOrigin]::Begin) | Out-Null
$patch = New-Object byte[] $ModifyBytes
[System.Random]::new(7).NextBytes($patch)
$fs.Write($patch, 0, $patch.Length)
$fs.Close()

java "-Dcdc.repo=$repo" -jar $Jar store $v1
java "-Dcdc.repo=$repo" -jar $Jar store $v2
java "-Dcdc.repo=$repo" -jar $Jar stats $v2

$fullCopyBytes = (Get-Item $v1).Length + (Get-Item $v2).Length
$dedupBytes = ((Get-ChildItem -Recurse -File $repo | Measure-Object Length -Sum).Sum)
Write-Host "fullCopyBytes=$fullCopyBytes"
Write-Host "dedupRepoBytes=$dedupBytes"
Write-Host ("savedPercent={0:N2}%" -f ((1 - $dedupBytes / $fullCopyBytes) * 100))
