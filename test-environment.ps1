param(
    [ValidateSet('Build', 'Server', 'Client', 'ClientWithModMenu', 'Combined', 'CombinedWithModMenu', 'Family', 'FamilyWithModMenu', 'Home', 'HomeUS', 'Target', 'TargetUS', 'Library', 'LibraryUS', 'Editor', 'EditorWithModMenu', 'EditorQuick', 'EditorQuickUS', 'Files', 'FilesUS', 'Guide', 'GuideUS', 'TutorialApi', 'GenerationServer', 'GenerationInterop')]
    [string]$Mode = 'Build',
    [string]$BiomesJar,
    [string]$BiomePack,
    [switch]$Packaged,
    [switch]$WithBiomes,
    [string]$EditorZip
)

if (($Packaged -or $WithBiomes) -and $Mode -notin @('Editor','EditorWithModMenu')) { throw 'Les JARs client exigent un profil Editor isolé.' }
if ($WithBiomes -and !$Packaged) { throw 'Utiliser -Packaged avec -WithBiomes.' }
if ($EditorZip) {
    if ($Mode -notin @('GenerationServer','GenerationInterop')) { throw 'Le ZIP éditeur exige une copie de serveur.' }
    $EditorZip = (Resolve-Path -LiteralPath $EditorZip -ErrorAction Stop).ProviderPath
    if (!$EditorZip.StartsWith("$PSScriptRoot\run-smoke-editor") -or $EditorZip -notlike '*\exports\customdimensions\*.zip') {
        throw 'Seul un export de test Editor local est autorisé.'
    }
}

$ErrorActionPreference = 'Stop'
if ($BiomesJar) {
    if ($Mode -ne 'GenerationInterop') { throw '-BiomesJar est réservé à GenerationInterop.' }
    $BiomesJar = (Resolve-Path -LiteralPath $BiomesJar).ProviderPath
}
if ($BiomePack) {
    if ($Mode -ne 'GenerationInterop' -and -not $Mode.StartsWith('Files')) { throw '-BiomePack exige GenerationInterop, Files ou FilesUS.' }
    $BiomePack = (Resolve-Path -LiteralPath $BiomePack).ProviderPath
    if ($BiomePack -notlike '*.zip' -or -not (Test-Path -LiteralPath $BiomePack -PathType Leaf)) {
        throw "Export ZIP Biomes invalide : $BiomePack"
    }
}

function Get-ProjectSmokeJar([string]$ProjectRoot) {
    $properties = Get-Content -LiteralPath (Join-Path $ProjectRoot 'gradle.properties') -Raw | ConvertFrom-StringData
    return Join-Path $ProjectRoot "build/libs/$($properties.mod_id)-$($properties.mod_version).jar"
}

function New-BiomeSmokePack([string]$Fixture, [string]$ExportZip, [string]$Destination) {
    if ($ExportZip) {
        Copy-Item -LiteralPath $ExportZip -Destination $Destination
        if ((Get-FileHash -LiteralPath $Destination).Hash -ne (Get-FileHash -LiteralPath $ExportZip).Hash) {
            throw "L'export Biomes a changé pendant la copie : $ExportZip"
        }
        return
    }
    Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
    $root = (Get-Item -LiteralPath $Fixture).FullName
    $zip = [System.IO.Compression.ZipFile]::Open($Destination, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($file in (Get-ChildItem -LiteralPath $root -File -Recurse)) {
            $entry = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $entry) | Out-Null
        }
    } finally { $zip.Dispose() }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    $resultFolder = Join-Path $PSScriptRoot 'validation/results'
    New-Item -ItemType Directory -Force -Path $resultFolder | Out-Null
    if ($Mode -eq 'Build') {
        & './gradlew.bat' build --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Compilation échouée.' }
        & python './validation/verify-artifact.py'
        if ($LASTEXITCODE -ne 0) { throw 'Vérification des ressources et JAR échouée.' }
        return
    }
    $gradleArguments = @('-PsmokeValidation', '--console=plain', '--offline', '--max-workers=1', '--no-parallel')
    $generation = $Mode -in @('GenerationServer', 'GenerationInterop')
    # All clients start in a clean profile. Only Server supplies the persistent test fixture.
    $fresh = $Mode -ne 'Server'
    $profile = if ($generation) { 'run-smoke-generation' } else { 'run-smoke-' + $Mode.ToLowerInvariant() }
    if ($fresh) { $profile += '-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') }
    if ($Mode -eq 'TutorialApi') { $gradleArguments += '-PtutorialApiValidation' }
    if ($Mode -eq 'GenerationInterop') {
        $dimensionsJar = Get-ProjectSmokeJar $PSScriptRoot
        $biomesRoot = Join-Path $PSScriptRoot '../../CustomBiomes/Fabric_26.3'
        if (-not $BiomesJar) {
            $BiomesJar = Get-ProjectSmokeJar $biomesRoot
        }
        foreach ($artifact in @($dimensionsJar, $BiomesJar)) {
            if (-not (Test-Path -LiteralPath $artifact -PathType Leaf) -or $artifact -notlike '*.jar' -or $artifact -like '*-sources.jar') {
                throw "JAR de production absent ou invalide : $artifact"
            }
        }
    }
    $profilePath = Join-Path $PSScriptRoot $profile
    New-Item -ItemType Directory -Force:(!$fresh) -Path $profilePath | Out-Null
    $marker = Join-Path $profilePath 'customdimensions-test-profile.txt'
    if (-not (Test-Path -LiteralPath $marker)) {
        if (Test-Path -LiteralPath (Join-Path $profilePath 'saves')) { throw 'Profil non marqué : abandon.' }
        Set-Content -LiteralPath $marker -Value 'Profil isolé Custom Dimensions.' -Encoding utf8
    }
    if ($Mode -eq 'Server' -or $generation) {
        if ($generation) {
            $source = Join-Path $PSScriptRoot 'run-smoke-server/smoke-world'
            if (-not (Test-Path -LiteralPath (Join-Path $source 'level.dat') -PathType Leaf) -or
                -not (Test-Path -LiteralPath 'run-smoke-server/customdimensions-test-profile.txt' -PathType Leaf)) {
                throw "Lancer Server avant $Mode."
            }
            Copy-Item -LiteralPath $source -Destination (Join-Path $profilePath 'smoke-world') -Recurse
            if ($EditorZip) {
                $packs = New-Item -ItemType Directory -Force -Path (Join-Path $profilePath 'smoke-world/datapacks')
                $uiPack = Join-Path $packs.FullName 'ui-dimension.zip'
                if (Test-Path -LiteralPath $uiPack) { throw 'Collision avec un pack existant.' }
                New-BiomeSmokePack '' $EditorZip $uiPack
                Get-FileHash -LiteralPath $uiPack | Format-List
                $gradleArguments += '-PuiDimensionValidation'
            }
            $gradleArguments += @('-PgenerationValidation', "-PsmokeServerRunDir=$profile")
            if ($Mode -eq 'GenerationInterop') {
                $packPath = Join-Path $profilePath 'biomes-v1.zip'
                New-BiomeSmokePack -Fixture (Join-Path $biomesRoot 'docs/interop/v1/pack') -ExportZip $BiomePack -Destination $packPath
                Get-FileHash -LiteralPath $packPath -Algorithm SHA256 | Format-List
                $mods = New-Item -ItemType Directory -Path (Join-Path $profilePath 'mods')
                foreach ($artifact in @($dimensionsJar, $BiomesJar)) {
                    $copy = Copy-Item -LiteralPath $artifact -Destination $mods.FullName -PassThru
                    $digest = Get-FileHash -LiteralPath $copy.FullName -Algorithm SHA256
                    if ($digest.Hash -ne (Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash) {
                        throw "Le JAR a changé pendant la copie : $artifact"
                    }
                    $digest | Format-List
                }
                $gradleArguments += '-PinteropValidation'
            }
        }
        $taskName = 'runSmokeServer'
        Set-Content -LiteralPath (Join-Path $profilePath 'eula.txt') -Value 'eula=true' -Encoding ascii
        Set-Content -LiteralPath (Join-Path $profilePath 'server.properties') -Encoding ascii -Value @(
            'level-name=smoke-world', 'level-seed=1729', 'online-mode=false', 'server-ip=127.0.0.1',
            'server-port=0', 'view-distance=2', 'simulation-distance=2', 'spawn-protection=0'
        )
    } else {
        $taskName = 'runSmokeClient'
        $locale = if ($Mode.EndsWith('US') -or $Mode -eq 'EditorWithModMenu') { 'en_us' } else { 'fr_fr' }
        if ($Mode.StartsWith('Guide')) {
            $gradleArguments += @('-PquickScreens',"-PguideValidation=$locale")
        } elseif ($fresh) {
            $prefs=Join-Path $profilePath 'config/customdimensions-guide.json'
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $prefs) | Out-Null
            Set-Content -LiteralPath $prefs -Encoding ascii -Value '{"version":1,"next":"","tabs":false}'
        }
        if ($Mode.StartsWith('Files')) {
            $gradleArguments += @('-PquickScreens',"-PfilesValidation=$locale")
            if ($BiomePack) {
                $folder=Join-Path $profilePath 'imports/customdimensions'
                New-Item -ItemType Directory -Force -Path $folder | Out-Null
                New-BiomeSmokePack '' $BiomePack (Join-Path $folder 'sample.zip')
                Get-FileHash -LiteralPath $BiomePack -Algorithm SHA256
            }
        }
        if ($Mode.StartsWith('Library')) { $gradleArguments += "-PlibraryValidation=$locale" }
        if ($Mode.StartsWith('Target')) { $gradleArguments += "-PtargetValidation=$locale" }
        if ($Mode.StartsWith('EditorQuick')) { $gradleArguments += '-PquickScreens' }
        if ($Mode.StartsWith('Editor')) { $gradleArguments += '-PeditorValidation' }
        if ($Mode.StartsWith('Home')) { $gradleArguments += "-PhomeValidation=$locale" }
        $gradleArguments += "-PsmokeClientRunDir=$profile"
        if ($Mode.EndsWith('WithModMenu')) { $gradleArguments += '-PwithModMenu' }
        if ($Packaged) {
            $artifacts = @(Get-ProjectSmokeJar $PSScriptRoot)
            if ($WithBiomes) {
                $artifacts += Get-ProjectSmokeJar (Join-Path $PSScriptRoot '../../CustomBiomes/Fabric_26.3')
                $gradleArguments += '-PwithBiomesValidation'
            }
            $mods = New-Item -ItemType Directory -Path (Join-Path $profilePath 'mods')
            foreach ($artifact in $artifacts) {
                $copy = Copy-Item -LiteralPath $artifact -Destination $mods.FullName -PassThru
                $digest = Get-FileHash -LiteralPath $copy.FullName -Algorithm SHA256
                if ($digest.Hash -ne (Get-FileHash -LiteralPath $artifact).Hash) { throw "Copie différente : $artifact" }
                $digest | Format-List
            }
            $gradleArguments += '-PinteropValidation'
        }
        $options = Join-Path $profilePath 'options.txt'
        if (-not (Test-Path -LiteralPath $options)) {
            Set-Content -LiteralPath $options -Encoding ascii -Value @(
                "lang:$locale", 'onboardAccessibility:false', 'pauseOnLostFocus:false', 'renderDistance:2', 'simulationDistance:5'
            )
        }
        $playable = Join-Path $profilePath 'saves/cd-playable'
        if (-not $Mode.StartsWith('Guide') -and -not $Mode.StartsWith('Files') -and -not $Mode.StartsWith('Library') -and $Mode -ne 'TargetUS' -and -not $Mode.StartsWith('Home') -and $Mode -ne 'TutorialApi' -and -not (Test-Path -LiteralPath (Join-Path $playable 'level.dat'))) {
            $source = Join-Path $PSScriptRoot 'run-smoke-server/smoke-world'
            if (-not (Test-Path -LiteralPath (Join-Path $source 'level.dat'))) { throw 'Lancer Server avant les tests client.' }
            if (Test-Path -LiteralPath $playable) { throw 'Monde de test existant mais incomplet.' }
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $playable) | Out-Null
            Copy-Item -LiteralPath $source -Destination $playable -Recurse
        }
        if ($Mode.StartsWith('Combined') -or $Mode.StartsWith('Family')) {
            $biomesJar = Join-Path $PSScriptRoot '../../CustomBiomes/Fabric_26.3/build/libs/custombiomes-0.1.0-dev+26.3.jar'
            if (-not (Test-Path -LiteralPath $biomesJar)) { throw 'JAR Custom Biomes absent.' }
            $mods = Join-Path $profilePath 'mods'
            New-Item -ItemType Directory -Force -Path $mods | Out-Null
            Copy-Item -LiteralPath $biomesJar -Destination $mods
            Get-FileHash -LiteralPath $biomesJar -Algorithm SHA256 | Format-List
        }
        if ($Mode.StartsWith('Family')) {
            foreach ($reference in @('CustomRecipies', 'CustomLootTables')) {
                $referenceRoot = Join-Path $PSScriptRoot "../../$reference/Fabric_26.3"
                $properties = Get-Content -LiteralPath (Join-Path $referenceRoot 'gradle.properties') -Raw | ConvertFrom-StringData
                $referenceJar = Join-Path $referenceRoot "build/libs/$($properties.mod_id)-$($properties.mod_version).jar"
                if (-not (Test-Path -LiteralPath $referenceJar)) { throw "JAR de référence absent : $referenceJar" }
                Copy-Item -LiteralPath $referenceJar -Destination $mods
                Get-FileHash -LiteralPath $referenceJar -Algorithm SHA256 | Format-List
            }
        }
    }
    $resultFile = Join-Path $profilePath 'smoke-result.json'
    if (Test-Path -LiteralPath $resultFile) { Remove-Item -LiteralPath $resultFile }
    & './gradlew.bat' $taskName @gradleArguments
    if ($LASTEXITCODE -ne 0) { throw "Échec Gradle : $Mode" }
    if (-not (Test-Path -LiteralPath $resultFile)) { throw "Résultat absent : $resultFile" }
    $result = Get-Content -LiteralPath $resultFile -Raw | ConvertFrom-Json
    if ($result.status -ne 'PASS') { throw "Échec de validation : $($result.error)" }
    Copy-Item -LiteralPath $resultFile -Destination (Join-Path $resultFolder "$Mode.json")
    Write-Output "PASS : $Mode"
} finally { Pop-Location }
