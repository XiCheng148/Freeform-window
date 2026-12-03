"""封裝 Freeform window 的兩個版本，需要 Python 3.9 以上版本。"""
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
MODULE = ROOT / "module"
OUT = ROOT / "dist"

def pack(name, names):
    with ZipFile(OUT / name, "w") as archive:
        for filename in names:
            data = (MODULE / filename).read_bytes()
            if b"\r" in data or data.startswith(b"\xef\xbb\xbf"):
                raise ValueError(f"{filename}: 請使用 LF 換行與不含 BOM 的 UTF-8 編碼")
            entry = ZipInfo(filename)
            entry.create_system = 3
            entry.external_attr = (0o100755 if filename.endswith(".sh") else 0o100644) << 16
            archive.writestr(entry, data, compress_type=ZIP_DEFLATED)
    with ZipFile(OUT / name) as archive:
        if archive.namelist() != names or archive.testzip() is not None:
            raise RuntimeError(f"{name}: ZIP 封裝內容有誤")
    print(OUT / name)

if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    pack("Freeform-window-v0.1.0-Magisk-KernelSU.zip",
         ["module.prop", "skip_mount", "service.sh", "action.sh", "freeform.sh"])
    pack("Freeform-window-v0.1.0-Shizuku.zip", ["freeform.sh"])
