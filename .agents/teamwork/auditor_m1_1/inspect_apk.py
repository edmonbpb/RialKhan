import zipfile
import os

apk_path = r"c:\Users\edmon\Desktop\rial kahn repo\app\build\outputs\apk\debug\app-debug.apk"

print(f"File exists: {os.path.exists(apk_path)}")
print(f"File size: {os.path.getsize(apk_path):,} bytes")

with zipfile.ZipFile(apk_path, 'r') as z:
    dex_files = [info for info in z.infolist() if info.filename.endswith('.dex')]
    print(f"\nDEX Files count: {len(dex_files)}")
    for d in dex_files:
        print(f"  {d.filename}: {d.file_size:,} bytes (compressed: {d.compress_size:,} bytes)")
    
    important = [info for info in z.infolist() if info.filename in ['AndroidManifest.xml', 'resources.arsc']]
    print(f"\nImportant manifest/resources:")
    for imp in important:
        print(f"  {imp.filename}: {imp.file_size:,} bytes")
    
    total_entries = len(z.infolist())
    print(f"\nTotal entries in APK: {total_entries}")
