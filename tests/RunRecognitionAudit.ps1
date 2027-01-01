param(
    [ValidateSet("discovery","holdout","independent","sweep","pairs","all","both")][string]$Set = "all",
    [ValidatePattern("^[A-Za-z0-9_-]+$")][string]$Label = "current",
    [string]$ParserPath = "app/src/main/java/com/simplebook/parser",
    [string]$GradleLib = "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.1.0\lib",
    [switch]$NoCompile,
    [switch]$RequirePass
)
$ErrorActionPreference = "Stop"
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/java.exe" } else { "java" }
Push-Location (Join-Path $PSScriptRoot "..")
try {
    $kotlin = (Get-ChildItem -Path $GradleLib -Filter "kotlin-stdlib-*.jar" | Select-Object -First 1).FullName
    if (!$kotlin) { throw "Point -GradleLib to Gradle 9.1.0/lib" }
    $output = "build/audit"
    New-Item -ItemType Directory -Path $output -Force | Out-Null
    $classes = "$output/$Label-benchmark.jar"
    if (!$NoCompile) {
        & $java '-Xmx768m' '-Dfile.encoding=UTF-8' -cp "$GradleLib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath $kotlin -jvm-target 17 -d $classes $ParserPath tests/RecognitionBenchmark.kt tests/IndependentBenchmark.kt tests/AmountSweep.kt tests/ReadingPairBenchmark.kt
        if ($LASTEXITCODE) { throw "Kotlin compilation failed" }
    }
    $groups = if ($Set -eq 'all') { @("discovery","holdout","independent","sweep","pairs") } elseif ($Set -eq 'both') { @("discovery","holdout") } else { @($Set) }
    $failed = 0
    foreach ($group in $groups) {
        if ($group -eq 'pairs') {
            & $java '-Xmx256m' '-Dfile.encoding=UTF-8' -cp "$classes;$kotlin" ReadingPairBenchmarkKt "$output/$Label-$group.tsv"
        } elseif ($group -eq 'sweep') {
            & $java '-Xmx256m' '-Dfile.encoding=UTF-8' -cp "$classes;$kotlin" AmountSweepKt "$output/$Label-$group.tsv"
        } elseif ($group -eq 'independent') {
            & $java '-Xmx256m' '-Dfile.encoding=UTF-8' -cp "$classes;$kotlin" IndependentBenchmarkKt "$output/$Label-$group.tsv"
        } else {
            & $java '-Xmx256m' '-Dfile.encoding=UTF-8' -cp "$classes;$kotlin" RecognitionBenchmarkKt $group "$output/$Label-$group.tsv"
        }
        if ($LASTEXITCODE) { throw "Benchmark failed for $group" }
        if ($RequirePass) {
            $rows = @(Import-Csv -LiteralPath "$output/$Label-$group.tsv" -Delimiter ([char]9) -Encoding UTF8)
            $expected = @{discovery=2071;holdout=392;independent=144;sweep=5120;pairs=240}
            if ($rows.Count -ne $expected[$group]) { throw "Incomplete set $group" }
            $bad = @($rows | Where-Object { $_.result -notin @("correct","skip") -or $_.shopMatch -eq "no" })
            if ($bad.Count) {
                $failed += $bad.Count
                Write-Warning "$group failed $($bad.Count) e.g. $($bad[0].id)"
            }
        }
    }
    if ($failed) { throw "$failed cases failed. See the TSV files in $output" }
} finally {
    Pop-Location
}
