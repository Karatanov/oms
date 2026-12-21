param([string]$ReaderJar = 'build/geoip/maxmind-db-4.2.0.jar', [string]$Database = 'build/geoip/country.mmdb',
    [string]$VpnDatabase = 'build/vpn/networks.txt')
$ErrorActionPreference = 'Stop'
$taskCache = Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1'
function GeoJars([string[]]$paths) {
    @($paths | ForEach-Object { Get-ChildItem (Join-Path $taskCache $_) -Recurse -Filter '*.jar' } |
        Where-Object Name -NotMatch 'sources|javadoc' | Select-Object -ExpandProperty FullName)
}
$taskCompiler = GeoJars @('org.jetbrains.kotlin/kotlin-compiler-embeddable/2.3.0', 'org.jetbrains.kotlin/kotlin-stdlib/2.3.0',
    'org.jetbrains.kotlin/kotlin-script-runtime/2.3.0', 'org.jetbrains.kotlin/kotlin-reflect/2.2.21',
    'org.jetbrains.kotlin/kotlin-daemon-embeddable/2.3.0', 'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm', 'org.jetbrains/annotations')
$taskOutput = Join-Path $env:TEMP ('oms-geoip-tests-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $taskOutput | Out-Null
$taskDependencies = @($taskOutput, (Resolve-Path $ReaderJar).Path) +
    @(Get-ChildItem server/build/install/server/lib -Filter '*.jar' | Select-Object -ExpandProperty FullName) +
    @(GeoJars @('org.jetbrains.kotlin/kotlin-stdlib/2.3.0', 'org.jetbrains.kotlin/kotlin-test', 'org.jetbrains.kotlin/kotlin-test-junit', 'junit/junit', 'org.hamcrest/hamcrest-core'))
$taskJava = Join-Path $env:USERPROFILE '.jdks/jbr-21.0.11/bin/java.exe'
$taskSources = @('server/src/main/kotlin/oms/urp3/service/TrafficClientAddress.kt',
    'server/src/main/kotlin/oms/urp3/service/GeoIpCountryDatabase.kt',
    'server/src/main/kotlin/oms/urp3/service/VpnNetworkDatabase.kt',
    'server/src/test/kotlin/oms/urp3/service/TrafficClientAddressTest.kt',
    'server/src/test/kotlin/oms/urp3/service/GeoIpCountryDatabaseTest.kt',
    'server/src/test/kotlin/oms/urp3/service/VpnNetworkDatabaseTest.kt')
& $taskJava -cp ($taskCompiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath ($taskDependencies -join ';') -d $taskOutput @taskSources
if ($LASTEXITCODE -ne 0) { throw 'GeoIP Kotlin compilation failed' }
$taskPreviousDatabase = $env:OMS_GEOIP_TEST_DATABASE
$taskPreviousVpnDatabase = $env:OMS_VPN_TEST_DATABASE
try {
    $env:OMS_GEOIP_TEST_DATABASE = (Resolve-Path $Database).Path
    $env:OMS_VPN_TEST_DATABASE = (Resolve-Path $VpnDatabase).Path
    & $taskJava '-Dstdout.encoding=UTF-8' -cp ($taskDependencies -join ';') org.junit.runner.JUnitCore oms.urp3.service.TrafficClientAddressTest oms.urp3.service.GeoIpCountryDatabaseTest oms.urp3.service.VpnNetworkDatabaseTest
    if ($LASTEXITCODE -ne 0) { throw 'GeoIP tests failed' }
} finally {
    $env:OMS_GEOIP_TEST_DATABASE = $taskPreviousDatabase
    $env:OMS_VPN_TEST_DATABASE = $taskPreviousVpnDatabase
}
