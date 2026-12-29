"""Fetch the two pinned official PaddleOCR inference archives, never user images."""
import hashlib
from pathlib import Path
import tarfile
from urllib.request import urlopen

BASE = "https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/"
ROOT = Path(__file__).resolve().parent / "models"
MODELS = (
    ("det", "PP-OCRv5_mobile_det_infer",
     "50446e5d01ac2a73d5319c89513281f6578414c888c602f9af13f93feefffc58"),
    ("rec", "en_PP-OCRv5_mobile_rec_infer",
     "e595b4cf2ffad19fbb5a61ba345d63939577a3ab8717b6e5995642590c9101b4"),
)


def fetch():
    ROOT.mkdir(exist_ok=True)
    for key, name, expected in MODELS:
        archive = ROOT / f"{key}.tar"
        if not archive.exists() or hashlib.sha256(archive.read_bytes()).hexdigest() != expected:
            print(f"Downloading {name}...")
            with urlopen(BASE + name + ".tar", timeout=90) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != expected:
                raise ValueError(f"Unexpected content for {name}. Check the download source.")
            archive.write_bytes(data)
        folder = ROOT / name
        folder.mkdir(exist_ok=True)
        with tarfile.open(archive) as files:
            for filename in ("inference.json", "inference.pdiparams", "inference.yml"):
                with files.extractfile(f"{name}/{filename}") as item:
                    (folder / filename).write_bytes(item.read())
        print(f"OK  {name}")


if __name__ == "__main__":
    fetch()
