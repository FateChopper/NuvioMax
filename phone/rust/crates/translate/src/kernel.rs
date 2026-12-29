//! Multiplying small whole numbers, where nearly all the time goes.

/// For each row of `a`, its product with each row of `b`. Both have `width` numbers in a row.
pub fn multiply(a: &[i8], b: &[i8], width: usize, out: &mut Vec<i32>) {
    out.clear();
    #[cfg(target_arch = "x86_64")]
    if std::arch::is_x86_feature_detected!("avx2") {
        // SAFETY: this processor has what the function was compiled for.
        return unsafe { multiply_avx2(a, b, width, out) };
    }
    #[cfg(target_arch = "aarch64")]
    if std::arch::is_aarch64_feature_detected!("dotprod") {
        // SAFETY: as above.
        return unsafe { multiply_dotprod(a, b, width, out) };
    }
    multiply_anywhere(a, b, width, out);
}

/// Whether the processor has the instructions that make this fast.
pub fn is_fast() -> bool {
    #[cfg(target_arch = "x86_64")]
    return is_x86_feature_detected!("avx2");
    #[cfg(target_arch = "aarch64")]
    return std::arch::is_aarch64_feature_detected!("dotprod");
    #[allow(unreachable_code)]
    false
}

/// Four rows of `b` at a time with all of `a`, so that `b` is read from memory once.
#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
fn multiply_avx2(a: &[i8], b: &[i8], width: usize, out: &mut Vec<i32>) {
    use std::arch::x86_64::*;
    if !width.is_multiple_of(32) {
        return multiply_anywhere(a, b, width, out);
    }
    let ones = _mm256_set1_epi16(1);
    by_fours(a, b, width, out, |row, four| {
        let mut sums = [_mm256_setzero_si256(); 4];
        for at in (0..width).step_by(32) {
            // SAFETY: `at + 32` is at most `width`, which `row` has and `four` has four times.
            unsafe {
                let x = _mm256_loadu_si256(row.as_ptr().add(at).cast());
                let size = _mm256_abs_epi8(x);
                for (index, sum) in sums.iter_mut().enumerate() {
                    let y = _mm256_loadu_si256(four.as_ptr().add(index * width + at).cast());
                    // No number is -128, so two products fit in 16 bits.
                    let pairs = _mm256_maddubs_epi16(size, _mm256_sign_epi8(y, x));
                    *sum = _mm256_add_epi32(*sum, _mm256_madd_epi16(pairs, ones));
                }
            }
        }
        let halves = _mm256_hadd_epi32(_mm256_hadd_epi32(sums[0], sums[1]), _mm256_hadd_epi32(sums[2], sums[3]));
        let all = _mm_add_epi32(_mm256_castsi256_si128(halves), _mm256_extracti128_si256::<1>(halves));
        let mut four = [0; 4];
        // SAFETY: `four` has room for the four numbers.
        unsafe { _mm_storeu_si128(four.as_mut_ptr().cast(), all) };
        four
    });
}

/// As above, with the instruction that newer ARM processors have for it.
#[cfg(target_arch = "aarch64")]
#[target_feature(enable = "dotprod")]
fn multiply_dotprod(a: &[i8], b: &[i8], width: usize, out: &mut Vec<i32>) {
    use std::arch::aarch64::*;
    if !width.is_multiple_of(16) {
        return multiply_anywhere(a, b, width, out);
    }
    by_fours(a, b, width, out, |row, four| {
        let mut sums = [vdupq_n_s32(0); 4];
        for at in (0..width).step_by(16) {
            // SAFETY: `at + 16` is at most `width`, which `row` has and `four` has four times.
            unsafe {
                let x = vld1q_s8(row.as_ptr().add(at));
                for (index, sum) in sums.iter_mut().enumerate() {
                    *sum = vdotq_s32(*sum, x, vld1q_s8(four.as_ptr().add(index * width + at)));
                }
            }
        }
        sums.map(|sum| vaddvq_s32(sum))
    });
}

#[cfg(any(target_arch = "x86_64", target_arch = "aarch64"))]
#[inline(always)]
fn by_fours(a: &[i8], b: &[i8], width: usize, out: &mut Vec<i32>, four: impl Fn(&[i8], &[i8]) -> [i32; 4]) {
    let rows = b.len() / width;
    out.resize(a.len() / width * rows, 0);
    let fours = b.chunks_exact(4 * width);
    for (index, other) in fours.remainder().chunks_exact(width).enumerate() {
        for (row, out) in a.chunks_exact(width).zip(out.chunks_exact_mut(rows)) {
            out[rows / 4 * 4 + index] = dot(row, other);
        }
    }
    for (index, others) in fours.enumerate() {
        for (row, out) in a.chunks_exact(width).zip(out.chunks_exact_mut(rows)) {
            out[index * 4..index * 4 + 4].copy_from_slice(&four(row, others));
        }
    }
}

/// The compiler turns this into the vector instructions of whichever function it is inlined in.
#[inline(always)]
fn multiply_anywhere(a: &[i8], b: &[i8], width: usize, out: &mut Vec<i32>) {
    for row in a.chunks_exact(width) {
        out.extend(b.chunks_exact(width).map(|other| dot(row, other)));
    }
}

#[inline(always)]
fn dot(a: &[i8], b: &[i8]) -> i32 {
    let ((a, a_rest), (b, b_rest)) = (a.as_chunks::<32>(), b.as_chunks::<32>());
    let mut sum = 0;
    for (a, b) in a.iter().zip(b) {
        let mut part = 0;
        for index in 0..32 {
            part += i32::from(i16::from(a[index]) * i16::from(b[index]));
        }
        sum += part;
    }
    sum + a_rest.iter().zip(b_rest).map(|(a, b)| i32::from(*a) * i32::from(*b)).sum::<i32>()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn multiplies_like_by_hand() {
        let numbers = |seed: i32, count: i32| -> Vec<i8> {
            (0..count).map(|index| ((index * 7919 + seed) % 255 - 127) as i8).collect()
        };
        for width in [70, 256] {
            let (a, b) = (numbers(3, 3 * width as i32), numbers(11, 5 * width as i32));
            let mut out = Vec::new();
            multiply(&a, &b, width, &mut out);
            let by_hand: Vec<i32> = (0..15)
                .map(|index| {
                    let (row, other) = (index / 5, index % 5);
                    (0..width).map(|at| i32::from(a[row * width + at]) * i32::from(b[other * width + at])).sum()
                })
                .collect();
            assert_eq!(out, by_hand);
        }
        // The largest there are.
        let (a, b) = (vec![-127; 64], [vec![127; 64], vec![-127; 64]].concat().repeat(2));
        let mut out = Vec::new();
        multiply(&a, &b, 64, &mut out);
        assert_eq!(out, [-1, 1, -1, 1].map(|sign| sign * 64 * 127 * 127));
    }
}
