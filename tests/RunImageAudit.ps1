# 已安装目标 APK 和测试 APK 后运行。仅绘制合成图片，不打开支付应用。
param(
    [Parameter(Mandatory)][ValidatePattern("^[A-Za-z0-9_.:-]+$")][string]$Serial,
    [ValidatePattern("^[A-Za-z0-9_-]+$")][string]$Label = "current",
    [ValidateSet("imageAudit","imageHoldout","imageSafety","imageLayout","walletMatrix")][string[]]$Suite = @("imageAudit","imageHoldout","imageSafety","imageLayout"),
    [string]$Adb = "adb",
    [switch]$RequirePass
)
$ErrorActionPreference = "Stop"
$runner = "com.simplebook.test/com.simplebook.RecognitionDeviceCheck"
$folder = Join-Path (Join-Path $PSScriptRoot "..") "build/audit"
New-Item -Path $folder -ItemType Directory -Force | Out-Null
$expected = @{imageAudit=144;imageHoldout=48;imageSafety=72;imageLayout=60;walletMatrix=48}
$encoding = [System.Text.UTF8Encoding]::new($false)
if ((& $Adb -s $Serial get-state) -ne "device") { throw "Android device unavailable" }
$failed = @()
foreach ($name in $Suite) {
    Write-Output "Running $name on $Serial"
    $pi = [System.Diagnostics.ProcessStartInfo]::new()
    $pi.FileName = $Adb
    $pi.Arguments = "-s $Serial shell am instrument -w -e suite $name $runner"
    $pi.UseShellExecute = $false
    $pi.RedirectStandardOutput = $true
    $pi.StandardOutputEncoding = $encoding
    $pi.CreateNoWindow = $true
    $test = [System.Diagnostics.Process]::Start($pi)
    try {
        $lines = [System.Collections.Generic.List[string]]::new()
        $count = 0
        $marker = if ($name -eq "walletMatrix") { "^WTEST\s" } else { "^PIC\s" }
        while ($null -ne ($line = $test.StandardOutput.ReadLine())) {
            $lines.Add($line)
            if ($line -match $marker) {
                $count++
                if ($count % 12 -eq 0) { Write-Output "$name $count / $($expected[$name])" }
            }
        }
        $test.WaitForExit()
        $summary = @($lines | Where-Object { $_ -match "^SUMMARY " })
        if ($test.ExitCode -or $count -ne $expected[$name] -or $summary.Count -ne 1) {
            $lines | Select-Object -Last 10 | Write-Output
            throw "Incomplete device check. Existing $name results were left unchanged."
        }
        [System.IO.File]::WriteAllLines((Join-Path $folder "$Label-$name.txt"), $lines, $encoding)
        Write-Output $summary
        $wanted = "SUMMARY $count/$count unsafe=0 wrong=0"
        $passed = if ($name -eq "walletMatrix") {
            $summary[0].StartsWith("$wanted history=8/8 ")
        } else { $summary[0] -eq $wanted }
        if ($RequirePass -and !$passed) {
            $failed += $name
        }
    } finally {
        $test.Dispose()
    }
}
if ($failed.Count) { throw "Cases failed in $failed. Inspect the output files in $folder" }
