param([string]$SourceDirectory = '')
$ErrorActionPreference = 'Stop'
$taskCache = Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1'
function PdfInspectionJars([string[]]$paths) {
    @($paths | ForEach-Object { Get-ChildItem (Join-Path $taskCache $_) -Recurse -Filter '*.jar' } |
        Where-Object Name -NotMatch 'sources|javadoc' | Select-Object -ExpandProperty FullName)
}
$taskCompiler = PdfInspectionJars @('org.jetbrains.kotlin/kotlin-compiler-embeddable/2.3.0', 'org.jetbrains.kotlin/kotlin-stdlib/2.3.0',
    'org.jetbrains.kotlin/kotlin-script-runtime/2.3.0', 'org.jetbrains.kotlin/kotlin-reflect/2.2.21',
    'org.jetbrains.kotlin/kotlin-daemon-embeddable/2.3.0', 'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm', 'org.jetbrains/annotations')
$taskOutput = Join-Path $env:TEMP ('oms-pdf-inspection-tests-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $taskOutput | Out-Null
$taskDependencies = @($taskOutput) + @(Get-ChildItem server/build/install/server/lib -Filter '*.jar' | Select-Object -ExpandProperty FullName) +
    @(PdfInspectionJars @('org.jetbrains.kotlin/kotlin-stdlib/2.3.0', 'org.jetbrains.kotlin/kotlin-test', 'org.jetbrains.kotlin/kotlin-test-junit', 'junit/junit', 'org.hamcrest/hamcrest-core', 'org.apache.pdfbox', 'commons-logging/commons-logging'))
$taskJava = Join-Path $env:USERPROFILE '.jdks/jbr-21.0.11/bin/java.exe'
& $taskJava -cp ($taskCompiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath ($taskDependencies -join ';') -d $taskOutput server/src/main/kotlin/oms/urp3/service/PdfInspectionMetadata.kt server/src/test/kotlin/oms/urp3/service/PdfInspectionMetadataTest.kt
if ($LASTEXITCODE -ne 0) { throw 'PDF inspection compilation failed' }
$taskPrevious = $env:OMS_SPOT_CHECK_DIR
try {
    $env:OMS_SPOT_CHECK_DIR = $SourceDirectory
    & $taskJava '-Dstdout.encoding=UTF-8' -cp ($taskDependencies -join ';') org.junit.runner.JUnitCore oms.urp3.service.PdfInspectionMetadataTest
    if ($LASTEXITCODE -ne 0) { throw 'PDF inspection tests failed' }
} finally { $env:OMS_SPOT_CHECK_DIR = $taskPrevious }
