import zipfile

apk_path = r"c:\Users\edmon\Desktop\rial kahn repo\app\build\outputs\apk\debug\app-debug.apk"

with zipfile.ZipFile(apk_path, 'r') as z:
    for dex_name in [f'classes{i if i > 1 else ""}.dex' for i in range(1, 8)]:
        try:
            data = z.read(dex_name)
            found = []
            for target in [b'com/rialkhan/app', b'HistoryItemEntity', b'ChatMessageEntity', b'AppDatabase', b'HistoryDao', b'ChatDao']:
                if target in data:
                    found.append(target.decode())
            if found:
                print(f"{dex_name}: found {found}")
        except KeyError:
            pass
