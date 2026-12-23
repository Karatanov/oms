# Compile the pure production predicate without Gradle's loopback daemon.
$ErrorActionPreference = 'Stop'
$periodCache = Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1'
function PeriodJars([string[]]$paths) {
    @($paths | ForEach-Object {
        Get-ChildItem (Join-Path $periodCache $_) -Recurse -Filter '*.jar' |
            Where-Object Name -NotMatch 'sources|javadoc' | Select-Object -ExpandProperty FullName
    })
}
$periodCompiler = PeriodJars @('org.jetbrains.kotlin/kotlin-compiler-embeddable/2.3.0', 'org.jetbrains.kotlin/kotlin-stdlib/2.3.0',
    'org.jetbrains.kotlin/kotlin-script-runtime/2.3.0', 'org.jetbrains.kotlin/kotlin-reflect/2.2.21',
    'org.jetbrains.kotlin/kotlin-daemon-embeddable/2.3.0', 'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm', 'org.jetbrains/annotations')
$periodOutput = Join-Path $env:TEMP ('oms-inspection-period-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $periodOutput | Out-Null
$periodDeps = @($periodOutput) + (PeriodJars @('org.jetbrains.kotlin/kotlin-stdlib/2.3.0', 'org.jetbrains.kotlin/kotlin-test',
    'org.jetbrains.kotlin/kotlin-test-junit', 'junit/junit', 'org.hamcrest/hamcrest-core'))
$periodJava = Join-Path $env:USERPROFILE '.jdks/jbr-21.0.11/bin/java.exe'
& $periodJava -cp ($periodCompiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect `
    -classpath ($periodDeps -join ';') -d $periodOutput `
    composeApp/src/webMain/kotlin/oms/screens/InspectionPeriod.kt composeApp/src/webTest/kotlin/oms/screens/InspectionPeriodTest.kt
if ($LASTEXITCODE -ne 0) { throw 'Inspection period compilation failed' }
& $periodJava -cp ($periodDeps -join ';') org.junit.runner.JUnitCore oms.screens.InspectionPeriodTest
if ($LASTEXITCODE -ne 0) { throw 'Inspection period tests failed' }
