//! 10-band graphic equalizer built from RBJ "Audio EQ Cookbook" peaking biquads.
//!
//! When every band is at 0 dB the equalizer is bypassed entirely, so the default costs no CPU.

use serde::{Deserialize, Serialize};

pub const BANDS: [f32; 10] = [31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0];
pub const MAX_GAIN_DB: f32 = 12.0;
const Q: f32 = 1.41;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EqSettings {
    pub enabled: bool,
    /// Gain per band in dB, clamped to ±12.
    pub gains: [f32; 10],
    /// Pre-amplification in dB (negative values avoid clipping when boosting).
    pub preamp: f32,
}

impl Default for EqSettings {
    fn default() -> Self {
        Self { enabled: false, gains: [0.0; 10], preamp: 0.0 }
    }
}

impl EqSettings {
    pub fn clamped(mut self) -> Self {
        for g in &mut self.gains {
            *g = g.clamp(-MAX_GAIN_DB, MAX_GAIN_DB);
        }
        self.preamp = self.preamp.clamp(-MAX_GAIN_DB, MAX_GAIN_DB);
        self
    }

    pub fn is_flat(&self) -> bool {
        !self.enabled || (self.preamp.abs() < 0.01 && self.gains.iter().all(|g| g.abs() < 0.01))
    }

    /// Built-in presets (names are translated in the UI).
    pub fn preset(name: &str) -> Option<Self> {
        let gains = match name {
            "flat" => [0.0; 10],
            "bass" => [6.0, 5.0, 4.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
            "treble" => [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 2.0, 4.0, 5.0, 6.0],
            "vocal" => [-2.0, -2.0, -1.0, 1.0, 3.0, 3.0, 2.0, 1.0, 0.0, -1.0],
            "loudness" => [5.0, 4.0, 1.0, 0.0, -1.0, 0.0, 0.0, 1.0, 4.0, 5.0],
            "focus" => [-3.0, -2.0, 0.0, 0.0, 1.0, 1.0, 0.0, -1.0, -2.0, -3.0],
            _ => return None,
        };
        let peak = gains.iter().cloned().fold(0.0f32, f32::max);
        Some(Self { enabled: name != "flat", gains, preamp: -peak / 2.0 })
    }
}

#[derive(Debug, Clone, Copy, Default)]
struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
}

impl Biquad {
    fn peaking(rate: f32, freq: f32, gain_db: f32) -> Self {
        let a = 10f32.powf(gain_db / 40.0);
        let w0 = 2.0 * std::f32::consts::PI * freq / rate;
        let alpha = w0.sin() / (2.0 * Q);
        let cos = w0.cos();
        let a0 = 1.0 + alpha / a;
        Self {
            b0: (1.0 + alpha * a) / a0,
            b1: (-2.0 * cos) / a0,
            b2: (1.0 - alpha * a) / a0,
            a1: (-2.0 * cos) / a0,
            a2: (1.0 - alpha / a) / a0,
        }
    }
}

#[derive(Debug, Clone, Copy, Default)]
struct State {
    x1: f32,
    x2: f32,
    y1: f32,
    y2: f32,
}

/// Per-stream equalizer state (one filter chain per channel).
pub struct Equalizer {
    rate: u32,
    channels: usize,
    filters: Vec<Biquad>,
    states: Vec<State>,
    preamp: f32,
    flat: bool,
}

impl Equalizer {
    pub fn new(rate: u32, channels: u16, settings: &EqSettings) -> Self {
        let mut eq = Self { rate, channels: channels.max(1) as usize, filters: Vec::new(), states: Vec::new(), preamp: 1.0, flat: true };
        eq.update(settings);
        eq
    }

    pub fn update(&mut self, s: &EqSettings) {
        self.flat = s.is_flat();
        self.preamp = 10f32.powf(s.preamp / 20.0);
        let nyquist = self.rate as f32 / 2.0;
        self.filters = BANDS
            .iter()
            .zip(s.gains.iter())
            .filter(|(f, g)| **f < nyquist * 0.9 && g.abs() >= 0.01)
            .map(|(f, g)| Biquad::peaking(self.rate as f32, *f, g.clamp(-MAX_GAIN_DB, MAX_GAIN_DB)))
            .collect();
        self.states = vec![State::default(); self.filters.len() * self.channels];
    }

    pub fn is_bypassed(&self) -> bool {
        self.flat
    }

    /// Processes one sample of channel `ch` (interleaved streams: ch = index % channels).
    #[inline]
    pub fn process(&mut self, ch: usize, x: f32) -> f32 {
        if self.flat {
            return x;
        }
        let mut v = x * self.preamp;
        let base = (ch % self.channels) * self.filters.len();
        for (i, f) in self.filters.iter().enumerate() {
            let s = &mut self.states[base + i];
            let y = f.b0 * v + f.b1 * s.x1 + f.b2 * s.x2 - f.a1 * s.y1 - f.a2 * s.y2;
            s.x2 = s.x1;
            s.x1 = v;
            s.y2 = s.y1;
            s.y1 = y;
            v = y;
        }
        v.clamp(-1.0, 1.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rms_after(eq: &mut Equalizer, freq: f32) -> f32 {
        let rate = 44100.0;
        let n = 44100;
        let mut acc = 0.0;
        for i in 0..n {
            let x = 0.25 * (2.0 * std::f32::consts::PI * freq * i as f32 / rate).sin();
            let y = eq.process(0, x);
            if i > n / 2 {
                acc += y * y;
            }
        }
        (acc / (n / 2) as f32).sqrt()
    }

    #[test]
    fn flat_is_identity() {
        let mut eq = Equalizer::new(44100, 2, &EqSettings::default());
        assert!(eq.is_bypassed());
        assert_eq!(eq.process(0, 0.123), 0.123);
    }

    #[test]
    fn boost_raises_only_its_band() {
        let mut s = EqSettings { enabled: true, ..Default::default() };
        s.gains[5] = 12.0; // 1 kHz
        let base = 0.25 / 2f32.sqrt();
        let mut eq = Equalizer::new(44100, 1, &s);
        let at_1k = rms_after(&mut eq, 1000.0);
        assert!(at_1k > base * 3.0, "1 kHz boosted ~4x, got {at_1k}");
        let mut eq = Equalizer::new(44100, 1, &s);
        let at_60 = rms_after(&mut eq, 60.0);
        assert!((at_60 / base - 1.0).abs() < 0.1, "60 Hz untouched, got {at_60}");
    }

    #[test]
    fn presets_exist_and_clamp() {
        assert!(EqSettings::preset("bass").unwrap().enabled);
        assert!(EqSettings::preset("nope").is_none());
        let s = EqSettings { enabled: true, gains: [40.0; 10], preamp: -99.0 }.clamped();
        assert_eq!(s.gains[0], MAX_GAIN_DB);
        assert_eq!(s.preamp, -MAX_GAIN_DB);
    }
}
