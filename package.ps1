<#
  Builds the fat jar and wraps it with jpackage.

    ./package.ps1                  # Windows installer wizard (needs WiX Toolset: winget install WiXToolset.WiXToolset)
    ./package.ps1 -Type msi        # MSI instead of EXE
    ./package.ps1 -Type app-image  # plain folder with intelliP.exe, no WiX needed

  Output: dist/
#>
param(
    [ValidateSet('exe', 'msi', 'app-image')]
    [string]$Type = 'exe',
    [switch]$SkipBuild,
    [switch]$PerUser,   # install for the current user only (no admin prompt)
    # Installer version. Defaults to the pom version without -SNAPSHOT. jpackage derives the MSI ProductCode from the
    # upgrade UUID and this version, so two installers with the same version are the same product: Windows Installer
    # refuses the second one ("Another version of this product is already installed"). Give every build that will be
    # installed over another one a higher version (CI passes the release tag without its v).
    [string]$AppVersion,
    # The fat jar to package. Defaults to target/intelliP-<pom version>.jar (CI builds it under the tag's version).
    [string]$JarPath
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$pomVersion = ([xml](Get-Content pom.xml)).project.version
$version = if ($AppVersion) { $AppVersion } else { $pomVersion -replace '-SNAPSHOT$', '' }
# MSI versions: up to three numbers (major and minor 0-255, build 0-65535); Windows Installer ignores anything after.
if ($version -notmatch '^(\d+)\.(\d+)\.(\d+)$' -or [int]$Matches[1] -gt 255 -or [int]$Matches[2] -gt 255 -or [int]$Matches[3] -gt 65535) {
    throw "Invalid installer version '$version': expected major.minor.build (255.255.65535 at most)"
}
$jar = if ($JarPath) { $JarPath } else { "target/intelliP-$pomVersion.jar" }

if (-not $SkipBuild) {
    & ./mvnw clean package -DskipTests
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed' }
}
if (-not (Test-Path $jar)) { throw "Missing $jar" }

$stage = 'target/installer-input'
$dest = 'dist'
Remove-Item $stage, $dest -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $stage | Out-Null
Copy-Item $jar "$stage/intelliP.jar"

$jpArgs = @(
    '--type', $Type,
    '--name', 'intelliP',
    '--app-version', $version,
    '--vendor', 'asdrucorp',
    '--description', 'JetBrains-style IDE for Minecraft datapacks',
    '--input', $stage,
    '--main-jar', 'intelliP.jar',
    '--main-class', 'org.springframework.boot.loader.launch.JarLauncher',
    # jlink only sees the Spring Boot loader, not the nested libraries, and the bundled java also runs
    # Minecraft's data generator, so ship the full Java SE set plus what the server jar needs.
    # jpackage's default jlink options strip bin/java.exe; the data generator needs it to run the server jar.
    '--jlink-options', '--strip-debug --no-header-files --no-man-pages',
    '--add-modules','java.se,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.management,jdk.net,jdk.naming.dns',
    '--java-options', '--enable-native-access=ALL-UNNAMED',
    '--java-options', '--add-exports=java.desktop/sun.awt=ALL-UNNAMED',
    '--dest', $dest
)
if (Test-Path 'src/main/resources/icon.ico') { $jpArgs += '--icon', 'src/main/resources/icon.ico' }
if ($Type -ne 'app-image') {
    # Wizard pages: license (if any), install folder chooser, shortcut choice. The fixed UUID makes a newer
    # installer upgrade an existing install instead of installing side by side.
    $jpArgs += '--win-menu', '--win-menu-group', 'intelliP', '--win-shortcut', '--win-shortcut-prompt', '--win-dir-chooser',
        '--win-upgrade-uuid', '6f1d3c52-8a47-4b0e-9c1a-2d5e7b9a4f10', '--install-dir', 'intelliP'
    if ($PerUser) { $jpArgs += '--win-per-user-install' }
    foreach ($license in 'LICENSE', 'LICENSE.txt', 'LICENSE.md') {
        if (Test-Path $license) { $jpArgs += '--license-file', $license; break }
    }
}

& jpackage @jpArgs
if ($LASTEXITCODE -ne 0) { throw 'jpackage failed' }
Write-Host "Done: $dest"
