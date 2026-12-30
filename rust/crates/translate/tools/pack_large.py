#!/usr/bin/env python3
"""Packs an OPUS-MT "transformer-big" model for src/model.rs: `pack_large.py FOLDER OUT`.

FOLDER holds model.safetensors, vocab.json, source.spm and target.spm as Hugging Face has them. Weights become 8-bit
with one scale for each row, and words get the numbers that they have in their .spm file, so that no list is needed to
translate between the two. OUT gets the model in parts of less than 100 MB, which GitHub takes, and both .spm files, all
compressed, and the lines for src/large.tsv are printed. Needs numpy and sentencepiece.
"""

import gzip
import hashlib
import json
import pathlib
import struct
import sys

import numpy as np
import sentencepiece

LAYERS = 6
PART = 85_000_000


class Weights:
    def __init__(self, path):
        self.data = path.read_bytes()
        size = struct.unpack("<Q", self.data[:8])[0]
        self.header = json.loads(self.data[8 : 8 + size])
        self.start = 8 + size

    def __getitem__(self, name):
        entry = self.header[name]
        assert entry["dtype"] == "F16", name
        first, last = entry["data_offsets"]
        data = np.frombuffer(self.data[self.start + first : self.start + last], np.float16)
        return data.reshape(entry["shape"]).astype(np.float32)


def words(folder, name, rows, bias, ids):
    """The rows of `rows` in the order of an .spm file, with the end of a sentence at 0 and the unknown word at 1."""
    pieces = sentencepiece.SentencePieceProcessor(str(folder / name))
    order = [ids.get(pieces.id_to_piece(index), ids["<unk>"]) for index in range(len(pieces))]
    assert [pieces.id_to_piece(index) for index in range(3)] == ["<unk>", "<s>", "</s>"]
    order[:3] = [ids["</s>"], ids["<unk>"], ids["<unk>"]]
    missing = [index for index in range(3, len(pieces)) if pieces.id_to_piece(index) not in ids]
    print(name, len(pieces), "words,", len(missing), "without a meaning")
    bias = bias[order].copy()
    bias[[1, 2, *missing]] = -1e9
    return rows[order], bias


def main():
    folder, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    weights = Weights(folder / "model.safetensors")
    ids = json.loads((folder / "vocab.json").read_text())
    parts = []

    def floats(name, values):
        parts.append((name, 0, 1, values.size, values.astype("<f4").tobytes()))

    def small(name, values):
        scale = np.maximum(np.abs(values).max(axis=1), 1e-9) / 127
        rounded = np.rint(values / scale[:, None]).astype(np.int8)
        parts.append((name, 1, *values.shape, scale.astype("<f4").tobytes() + rounded.tobytes()))

    shared, bias = weights["model.shared.weight"], weights["final_logits_bias"][0]
    small("source", words(folder, "source.spm", shared, bias, ids)[0])
    target, bias = words(folder, "target.spm", shared, bias, ids)
    small("target", target)
    floats("target.bias", bias)
    for side in ("encoder", "decoder"):
        for layer in range(LAYERS):
            old, new = f"model.{side}.layers.{layer}", f"{side}.{layer}"
            for attention in ["self_attn"] + ["encoder_attn"] * (side == "decoder"):
                for part in ("q_proj", "k_proj", "v_proj", "out_proj"):
                    small(f"{new}.{attention}.{part[0]}", weights[f"{old}.{attention}.{part}.weight"])
                    floats(f"{new}.{attention}.{part[0]}.bias", weights[f"{old}.{attention}.{part}.bias"])
            for part in ("fc1", "fc2"):
                small(f"{new}.{part}", weights[f"{old}.{part}.weight"])
                floats(f"{new}.{part}.bias", weights[f"{old}.{part}.bias"])
            for norm in ["self_attn", "final"] + ["encoder_attn"] * (side == "decoder"):
                floats(f"{new}.{norm}.norm", weights[f"{old}.{norm}_layer_norm.weight"])
                floats(f"{new}.{norm}.norm.bias", weights[f"{old}.{norm}_layer_norm.bias"])
    packed = [b"NUVIOMT1", struct.pack("<III", LAYERS, 16, len(parts))]
    for name, kind, rows, columns, data in parts:
        packed += [struct.pack("<BB", len(name), kind), name.encode(), struct.pack("<II", rows, columns), data]
    whole = b"".join(packed)
    out.mkdir(parents=True, exist_ok=True)
    files = [(f"model-{at // PART + 1}", "large", whole[at : at + PART]) for at in range(0, len(whole), PART)]
    files += [(name, name[:6], (folder / f"{name}.spm").read_bytes()) for name in ("source", "target")]
    for name, kind, data in files:
        packed = gzip.compress(data, 9, mtime=0)
        (out / f"{name}.gz").write_bytes(packed)
        print(kind, f"{name}.gz", len(packed), hashlib.sha256(packed).hexdigest(), sep="\t")


main()
