# English to Greek for subtitles

This is `opus-mt-tc-big-en-el` by the Language Technology Research Group at the University of Helsinki, from
https://huggingface.co/Helsinki-NLP/opus-mt-tc-big-en-el, under the
[Creative Commons Attribution 4.0 licence](https://creativecommons.org/licenses/by/4.0/) and the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Changed for NUVIO MAX: its weights were rounded to 8 bits, put in another order and packed into parts, with
`rust/crates/translate/tools/pack_large.py`. NUVIO MAX downloads the parts to translate subtitles on the device.

Paper: Jörg Tiedemann and others, "Democratizing neural machine translation with OPUS-MT",
https://doi.org/10.1007/s10579-023-09704-w
