$apkPath = 'app\build\outputs\apk\debug\app-debug.apk'
if (Test-Path $apkPath) {
    $item = Get-Item $apkPath
    Write-Output ("EXISTS: YES")
    Write-Output ("SIZE_BYTES: $($item.Length)")
    Write-Output ("LAST_WRITE: $($item.LastWriteTimeUtc.ToString('o'))")
    
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    try {
        $zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $apkPath).Path)
        Write-Output ("ZIP_VALID: YES")
        Write-Output ("ENTRY_COUNT: $($zip.Entries.Count)")
        $manifestEntry = $zip.Entries | Where-Object { $_.FullName -eq 'AndroidManifest.xml' }
        $classesDex = $zip.Entries | Where-Object { $_.FullName -like '*.dex' }
        $resources = $zip.Entries | Where-Object { $_.FullName -eq 'resources.arsc' }
        Write-Output ("MANIFEST_ENTRY: $($null -ne $manifestEntry)")
        Write-Output ("DEX_COUNT: $(($classesDex | Measure-Object).Count)")
        Write-Output ("RESOURCES_ENTRY: $($null -ne $resources)")
        
        # Test CRC reading for every entry to guarantee no corrupted streams
        $corrupt = 0
        foreach ($entry in $zip.Entries) {
            try {
                $stream = $entry.Open()
                $buffer = New-Object byte[] 4096
                while ($stream.Read($buffer, 0, $buffer.Length) -gt 0) { }
                $stream.Dispose()
            } catch {
                $corrupt++
                Write-Output ("CORRUPT_ENTRY: $($entry.FullName) - $($_.Exception.Message)")
            }
        }
        Write-Output ("CORRUPT_ENTRIES_COUNT: $corrupt")
        $zip.Dispose()
    } catch {
        Write-Output ("ZIP_VALID: NO - $($_.Exception.Message)")
    }
} else {
    Write-Output ("EXISTS: NO")
}
