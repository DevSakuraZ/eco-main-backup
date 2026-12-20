$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$pomPath = Join-Path $projectRoot 'pom.xml'
$maven = Get-Command mvn -ErrorAction SilentlyContinue

if (-not (Test-Path -LiteralPath $pomPath -PathType Leaf)) {
    throw "Maven project file not found: $pomPath"
}

if (-not $maven) {
    throw 'Apache Maven was not found on PATH. Install Maven 3.9 or newer and retry.'
}

$project = [xml](Get-Content -LiteralPath $pomPath)
$version = $project.project.version
$artifactPath = Join-Path $projectRoot ("..\Builds\{0}\SakuraMainEconomy-{0}.jar" -f $version)

Push-Location $projectRoot
try {
    & $maven.Source -f $pomPath clean package
    if ($LASTEXITCODE -ne 0) {
        throw "Maven build failed with exit code $LASTEXITCODE"
    }

    if (-not (Test-Path -LiteralPath $artifactPath -PathType Leaf)) {
        throw "Build completed but the expected JAR was not found: $artifactPath"
    }

    Write-Output "Build successful: $artifactPath"
}
finally {
    Pop-Location
}
