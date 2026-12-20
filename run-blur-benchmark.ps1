[CmdletBinding()]
param(
    [switch]$Smoke,
    [ValidateSet('Image','List','Maps')][string]$Group,
    [string[]]$Scenarios,
    [ValidateRange(1,100)][int]$Iterations,
    [ValidateRange(3,60)][int]$DurationSeconds,
    [ValidateRange(2,60)][int]$WarmupSeconds,
    [switch]$Resume,
    [switch]$AnalyzeOnly,
    [string]$RunDirectory,
    [string]$DeviceSerial,
    [string]$TraceProcessor,
    [switch]$DiscardNewTraces,
    [int]$Seed = 42
)
$ErrorActionPreference = 'Stop'
if (-not $env:JAVA_HOME) {
    $userJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    if ($userJavaHome -and (Test-Path -LiteralPath $userJavaHome)) { $env:JAVA_HOME = $userJavaHome }
}
$pythonCommand = Get-Command python -ErrorAction Stop
$runnerArgs = @((Join-Path $PSScriptRoot 'tools/blur-benchmark/run.py'))
foreach ($name in @('Smoke','Resume','AnalyzeOnly','DiscardNewTraces')) {
    if ($PSBoundParameters[$name]) { $runnerArgs += "--$name" }
}
foreach ($name in @('Group','Iterations','DurationSeconds','WarmupSeconds','RunDirectory','DeviceSerial','TraceProcessor','Seed')) {
    if ($PSBoundParameters.ContainsKey($name)) { $runnerArgs += @("--$name", [string]$PSBoundParameters[$name]) }
}
if ($Scenarios) { $runnerArgs += @('--Scenarios', ($Scenarios -join ',')) }
& $pythonCommand.Source @runnerArgs
exit $LASTEXITCODE
