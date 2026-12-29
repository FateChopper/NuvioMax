#!/usr/bin/env python3
"""Makes the recogniser that the apps download: OpenCV's SFace with each weight in one byte instead of four.

    pip install onnx numpy
    pack.py face_recognition_sface_2021dec.onnx faces-sface.onnx

The original is at https://huggingface.co/opencv/face_recognition_sface, under the Apache License 2.0. The network
still calculates with normal numbers: the weights are only stored smaller. What just matters for training is left out.
"""

import sys

import numpy as np
import onnx
from onnx import helper, numpy_helper

SMALLEST = 1000  # Shorter lists of numbers stay as they are.


def main(source, target):
    model = onnx.load(source)
    graph = model.graph
    renamed = {}
    kept = []
    for node in graph.node:
        node.input[:] = [renamed.get(name, name) for name in node.input]
        if node.op_type == "Dropout":
            renamed[node.output[0]] = node.input[0]
        else:
            kept.append(node)
    weights = {weight.name: numpy_helper.to_array(weight) for weight in graph.initializer}
    first, stored = [], []
    for name, values in weights.items():
        if not any(name in node.input for node in kept):
            continue
        if values.dtype != np.float32 or values.size < SMALLEST or values.ndim < 2:
            stored.append(numpy_helper.from_array(values, name))
            continue
        # A step size for each channel, so that one with large weights doesn't make the others coarse.
        steps = np.abs(values).reshape(values.shape[0], -1).max(axis=1) / 127
        steps = np.maximum(steps, 1e-12).astype(np.float32)
        small = np.rint(values / steps.reshape(-1, *[1] * (values.ndim - 1))).astype(np.int8)
        names = [name + "_small", name + "_step"]
        stored += [numpy_helper.from_array(small, names[0]), numpy_helper.from_array(steps, names[1])]
        first.append(helper.make_node("DequantizeLinear", names, [name], axis=0))
    inputs = [value for value in graph.input if value.name not in weights]
    packed = helper.make_graph(first + kept, "sface", inputs, graph.output, stored)
    version = max(13, *(entry.version for entry in model.opset_import if entry.domain in ("", "ai.onnx")))
    packed = helper.make_model(packed, opset_imports=[helper.make_opsetid("", version)], ir_version=8)
    if version != model.opset_import[0].version:
        print(f"The operators change from version {model.opset_import[0].version} to {version}")
    onnx.checker.check_model(packed)
    onnx.save(packed, target)


main(*sys.argv[1:])
