This is [jni](https://github.com/jni-rs/jni-rs) 0.22.5 from crates.io (MIT OR Apache-2.0, used here under Apache-2.0) with one change by NUVIO MAX.

Java's yes or no answers are read as one byte, because 64-bit ARM leaves the rest of the register undefined. See
`ByteAnswer` in `src/macros.rs` and the calls to `jni_yes_or_no!` and `jni_call_yes_or_no!` in `src/env.rs`.
Without it the Android TV app stopped at the start wherever ARM code is translated.
