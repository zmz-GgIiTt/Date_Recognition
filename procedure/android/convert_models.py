"""Offline build, paddlepaddle 3.1.1 and paddle2onnx 2.0.2rc3."""
from pathlib import Path
import yaml
import paddle2onnx
import onnxruntime as ort

base = Path(__file__).resolve().parent
dest = base / "assets"
dest.mkdir(exist_ok=True)
for name, folder in (("det", "PP-OCRv5_mobile_det_infer"), ("rec", "en_PP-OCRv5_mobile_rec_infer")):
    path = base.parent / "models" / folder
    model = dest / (name + ".onnx")
    paddle2onnx.export(str(path / "inference.json"), str(path / "inference.pdiparams"),
                       save_file=str(model), opset_version=14)
    session = ort.InferenceSession(str(model), providers=["CPUExecutionProvider"])
    print(name, session.get_inputs()[0].shape, session.get_outputs()[0].shape)
    if name == "rec":
        chars = yaml.safe_load((path / "inference.yml").read_text(encoding="utf8"))["PostProcess"]["character_dict"]
        (dest / "chars.txt").write_text("\n".join(chars + [" "]) + "\n", encoding="utf8")
