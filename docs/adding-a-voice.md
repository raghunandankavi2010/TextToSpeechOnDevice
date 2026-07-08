# Adding a new language voice (Play Asset Delivery)

This guide walks through adding a new MMS-TTS voice as an **on-demand** Play Asset
Delivery pack — the same pattern the Gujarati/Kannada/Marathi/Telugu voices use.
Example below adds **Tamil** (`tam`); substitute your language's MMS code throughout.

> MMS covers ~1100 languages. Find the code at
> <https://huggingface.co/facebook/mms-tts> (`facebook/mms-tts-<code>`).

---

## 1. Produce the quantized voice model

Each voice needs two files: `model.with_runtime_opt.ort` and `vocab.json`. Generate
them from the Hugging Face MMS-TTS checkpoint using the same INT8 pipeline as the
existing voices. In a Python venv (`pip install torch transformers onnx onnxruntime onnxscript`):

```python
# 1a. export the VITS model to fp32 ONNX (legacy exporter — dynamo fails on VITS)
import torch
from transformers import VitsModel
m = VitsModel.from_pretrained("facebook/mms-tts-tam").eval()
class W(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, input_ids): return s.m(input_ids=input_ids).waveform
torch.onnx.export(
    W(m), (torch.randint(1, 50, (1, 24)),), "tam.onnx",
    input_names=["input_ids"], output_names=["waveform"],
    dynamic_axes={"input_ids": {0: "batch", 1: "seq"}, "waveform": {0: "batch", 1: "samples"}},
    opset_version=17, do_constant_folding=True, dynamo=False,
)
```

```python
# 1b. static INT8 (QDQ) quantization — per-channel int8 weights + uint8 activations (XNNPACK path)
import json, numpy as np, onnx
from onnxruntime.quantization import quantize_static, CalibrationDataReader, QuantType, QuantFormat, CalibrationMethod
from onnxruntime.quantization.shape_inference import quant_pre_process

vocab = json.load(open("vocab.json"))          # the tam vocab.json (see step 2)
pool = [v for k, v in vocab.items() if k not in ("<unk>", "<pad>")]
rng = np.random.default_rng(0)

def calib_seqs(n=48):
    for L in np.linspace(8, 160, n).astype(int):
        ids = [0]
        for _ in range(int(L)): ids += [int(rng.choice(pool)), 0]   # pad-interspersed, like the app tokenizer
        yield np.array([ids], dtype=np.int64)

class Reader(CalibrationDataReader):
    def __init__(s, seqs): s.name = onnx.load("tam.prep.onnx").graph.input[0].name; s.it = iter(seqs)
    def get_next(s): x = next(s.it, None); return {s.name: x} if x is not None else None

quant_pre_process("tam.onnx", "tam.prep.onnx", skip_symbolic_shape=True)
quantize_static("tam.prep.onnx", "tam.int8.onnx", Reader(list(calib_seqs())),
                quant_format=QuantFormat.QDQ, per_channel=True,
                weight_type=QuantType.QInt8, activation_type=QuantType.QUInt8,
                calibrate_method=CalibrationMethod.MinMax,
                extra_options={"ActivationSymmetric": False, "WeightSymmetric": True})
```

```bash
# 1c. compile to .ort (Runtime optimization style — matches the shipped models)
python -m onnxruntime.tools.convert_onnx_models_to_ort tam.int8.onnx --optimization_style Runtime
# -> tam.int8.with_runtime_opt.ort  (rename to model.with_runtime_opt.ort)
```

**Always listen to a few samples** before shipping — static-quantized VITS vocoders
can occasionally buzz. See `PLAY_ASSET_DELIVERY.md` for the rollback path.

The `vocab.json` comes straight from the checkpoint:
`https://huggingface.co/facebook/mms-tts-tam/resolve/main/vocab.json`.

---

## 2. Create the asset-pack module

```
voice_tam/
├── build.gradle.kts
└── src/main/assets/tts/tam/
    ├── model.with_runtime_opt.ort
    └── vocab.json
```

`voice_tam/build.gradle.kts`:

```kotlin
plugins {
    alias(libs.plugins.android.asset.pack)
}

assetPack {
    packName = "voice_tam"
    dynamicDelivery {
        deliveryType = "on-demand"   // or "fast-follow" / "install-time" — see below
    }
}
```

> **Delivery types**
> - `on-demand` — downloaded when the app requests it (what we use; smallest base install).
> - `fast-follow` — auto-downloads in the background right after install.
> - `install-time` — packaged with the base app (no size saving; behaves like a bundled voice).

---

## 3. Register the module

`settings.gradle.kts`:

```kotlin
include(":voice_tam")
```

`app/build.gradle.kts` — add to the existing `assetPacks` set:

```kotlin
assetPacks += setOf(":voice_guj", ":voice_kan", ":voice_mar", ":voice_tel", ":voice_tam")
```

---

## 4. Add the language to the domain model

`app/.../domain/model/Language.kt` — add an entry with the pack name (non-null =
on-demand; use `null` to bundle it in the base app instead):

```kotlin
TAMIL("Tamil", "tam", "voice_tam"),
```

That's all the runtime wiring needed. `VoiceManager` resolves the pack by
`assetPackName`, `MmsOnnxSynthesizer` loads `tts/tam/…` from the delivered directory,
and the UI automatically shows the download/progress/retry states for the new voice.

---

## 5. (Optional) Add sample phrases to the UI

If you want the new language on the demo screen, add string resources and entries to
`SAMPLE_PHRASES` in `presentation/ui/tts/TtsScreen.kt`.

---

## 6. If you use the reduced ONNX Runtime build

A new voice can introduce operators/types the reduced runtime wasn't built with,
which would fail at load time. Regenerate the op config and rebuild the AAR:

```bash
# include the new .ort alongside the others, then:
python -m onnxruntime.tools.convert_onnx_models_to_ort <dir-of-all-.ort> \
    --optimization_style Runtime --enable_type_reduction --target_platform arm
# copy the produced required_operators_and_types.*.config over tools/reduced-ort/reduced_ops.config
tools/reduced-ort/build-reduced-ort.sh    # or let CI rebuild it (see .github/workflows)
```

Using the stock `com.microsoft.onnxruntime:onnxruntime-android` AAR? No rebuild needed.

---

## 7. Build & test

```bash
./gradlew :app:bundleRelease
```

On-demand packs aren't in a plain debug APK — test the download path with
`bundletool --local-testing` or an internal Play track (steps in `PLAY_ASSET_DELIVERY.md`).
