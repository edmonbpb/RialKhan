$sdk = 'C:\Users\edmon\AppData\Local\Android\Sdk\build-tools'
$aapt = Get-ChildItem -Path $sdk -Recurse -Filter 'aapt.exe' | Select-Object -First 1 -ExpandProperty FullName
if ($aapt) {
    Write-Output ("AAPT_PATH: $aapt")
    Write-Output "--- BADGING ACTIVITY INFO ---"
    & $aapt dump badging 'app\build\outputs\apk\debug\app-debug.apk' | Select-String -Pattern 'package|launchable-activity'
    Write-Output "--- XMLTREE LAUNCHMODE & TASKAFFINITY ---"
    & $aapt dump xmltree 'app\build\outputs\apk\debug\app-debug.apk' AndroidManifest.xml | Select-String -Pattern 'launchMode|taskAffinity' -Context 2, 2
} else {
    Write-Output "AAPT NOT FOUND"
}
