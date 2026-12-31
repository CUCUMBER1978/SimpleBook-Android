param(
    [string]$GradleLib = "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.1.0\lib"
)
$ErrorActionPreference = "Stop"
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/java.exe" } else { "java" }
Push-Location (Join-Path $PSScriptRoot "..")
try {
    $kotlin = (Get-ChildItem -Path $GradleLib -Filter "kotlin-stdlib-*.jar" | Select-Object -First 1).FullName
    if (!$kotlin) { throw "Point -GradleLib to Gradle 9.1.0/lib" }
    $output = "build/recognition"
    New-Item -ItemType Directory -Path $output -Force | Out-Null
    $tests = Get-ChildItem tests -Filter "*Check.kt"
    $classes = "$output/recognition-tests.jar"
    & $java '-Dfile.encoding=UTF-8' -cp "$GradleLib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath $kotlin -jvm-target 17 -d $classes app/src/main/java/com/simplebook/parser $tests.FullName
    if ($LASTEXITCODE) { throw "Kotlin compilation failed" }
    $failed = @()
    foreach ($test in $tests) {
        Write-Output $test.BaseName
        & $java '-Dfile.encoding=UTF-8' -cp "$classes;$kotlin" ($test.BaseName + "Kt")
        if ($LASTEXITCODE) { $failed += $test.Name }
    }
    if ($failed.Count) { throw "Failed suites: $failed" }
} finally {
    Pop-Location
}
