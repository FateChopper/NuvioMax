# Faces

Says which of a film's cast is in its paused picture. It runs on the device: no picture is sent anywhere, and nothing about a face is kept after the film.

It only chooses between the people it was given photos of, which are the cast of what is playing. Everyone else stays without a name.

| File | What it does |
|---|---|
| `src/detect.rs` | Finds the faces in a picture, with YuNet |
| `src/recognise.rs` | Turns a face into 128 numbers, with SFace |
| `src/lib.rs` | Compares them with the cast, and says nothing when it isn't sure |
| `src/eyes.rs` | All of it in one, which is what the apps use |

## Models

| Model | Licence | Where |
|---|---|---|
| [YuNet](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet) | [MIT](models/LICENSE-YuNet) | In the app, `models/yunet-2023mar.onnx`, 233 KB |
| [SFace](https://github.com/opencv/opencv_zoo/tree/main/models/face_recognition_sface) | [Apache-2.0](models/LICENSE-SFace) | `faces-sface.onnx`, 9.9 MB, which the app downloads once |

`tools/pack.py` makes `faces-sface.onnx` out of the original, smaller and with the same answers. The app checks its SHA-256, `model::SHA256`, so a new file needs a new number there.

## How well it does

Measured on 1,774 photos of 700 people from Labeled Faces in the Wild, with a cast of 24 and one photo each: 97.6% got the right name, 2.4% none and 0.03% a wrong one. Those are press photos. Films are darker and people turn away, so there it leaves more of them without a name.

`cargo run --release --example who` tries it on pictures of your own.
