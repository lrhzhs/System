//! Play queue: the list in *play order*, plus enough to undo shuffling.
//!
//! Every entry keeps `seq`, its place in the unshuffled order. Turning shuffle on moves the
//! current track to the front and shuffles the rest; turning it off sorts by `seq` again,
//! so the original order (including songs added meanwhile) comes back.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Repeat {
    #[default]
    Off,
    All,
    One,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Entry {
    pub id: i64,
    seq: u64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Queue {
    entries: Vec<Entry>,
    pos: usize,
    shuffle: bool,
    repeat: Repeat,
    #[serde(skip)]
    rng: u64,
}

impl Queue {
    pub fn new() -> Self {
        let seed = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0x9E37_79B9_7F4A_7C15);
        Self::with_seed(seed)
    }

    pub fn with_seed(seed: u64) -> Self {
        Self { rng: seed | 1, ..Default::default() }
    }

    fn next_rand(&mut self) -> u64 {
        if self.rng == 0 {
            self.rng = Self::new().rng;
        }
        // splitmix64
        self.rng = self.rng.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.rng;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    /// Fisher-Yates over the entries after index `keep` (which stays where it is).
    fn shuffle_after(&mut self, keep: usize) {
        let n = self.entries.len();
        let lo = keep + 1;
        if n <= lo + 1 {
            return;
        }
        for i in (lo + 1..n).rev() {
            let j = lo + (self.next_rand() % ((i - lo + 1) as u64)) as usize;
            self.entries.swap(i, j);
        }
    }

    // ------------------------------------------------------------------ reading

    pub fn ids(&self) -> Vec<i64> {
        self.entries.iter().map(|e| e.id).collect()
    }
    pub fn len(&self) -> usize {
        self.entries.len()
    }
    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
    /// Index of the current entry in play order.
    pub fn pos(&self) -> Option<usize> {
        (!self.entries.is_empty()).then_some(self.pos)
    }
    pub fn current(&self) -> Option<i64> {
        self.entries.get(self.pos).map(|e| e.id)
    }
    pub fn shuffle(&self) -> bool {
        self.shuffle
    }
    pub fn repeat(&self) -> Repeat {
        self.repeat
    }

    /// What plays after the current track finishes on its own (used for gapless pre-loading).
    pub fn peek_auto_next(&self) -> Option<usize> {
        let n = self.entries.len();
        if n == 0 {
            return None;
        }
        match self.repeat {
            Repeat::One => Some(self.pos),
            _ if self.pos + 1 < n => Some(self.pos + 1),
            Repeat::All => Some(0),
            Repeat::Off => None,
        }
    }

    // ----------------------------------------------------------------- movement

    /// Current track ended by itself. Returns the new current id, or None at the end of the queue.
    pub fn advance_auto(&mut self) -> Option<i64> {
        let next = self.peek_auto_next()?;
        self.pos = next;
        self.current()
    }

    /// "Next" button: like auto-advance, but repeat-one does not hold the user on the same song.
    pub fn next_track(&mut self) -> Option<i64> {
        let n = self.entries.len();
        if n == 0 {
            return None;
        }
        if self.pos + 1 < n {
            self.pos += 1;
        } else if self.repeat != Repeat::Off {
            self.pos = 0;
        } else {
            return None;
        }
        self.current()
    }

    /// "Previous" button (the caller restarts the song instead when it is past a few seconds).
    pub fn prev_track(&mut self) -> Option<i64> {
        let n = self.entries.len();
        if n == 0 {
            return None;
        }
        if self.pos > 0 {
            self.pos -= 1;
        } else if self.repeat == Repeat::All {
            self.pos = n - 1;
        }
        self.current()
    }

    pub fn jump(&mut self, index: usize) -> Option<i64> {
        if index < self.entries.len() {
            self.pos = index;
        }
        self.current()
    }

    // ------------------------------------------------------------------ editing

    /// Replaces the queue. `start` is an index into `ids`.
    pub fn set(&mut self, ids: &[i64], start: usize, shuffle: bool) {
        self.entries = ids.iter().enumerate().map(|(i, &id)| Entry { id, seq: i as u64 }).collect();
        self.pos = start.min(ids.len().saturating_sub(1));
        self.shuffle = false;
        self.set_shuffle(shuffle);
    }

    pub fn set_repeat(&mut self, r: Repeat) {
        self.repeat = r;
    }

    pub fn set_shuffle(&mut self, on: bool) {
        if self.entries.is_empty() {
            self.shuffle = on;
            return;
        }
        let cur = self.entries[self.pos];
        if on {
            self.entries.swap(0, self.pos);
            self.pos = 0;
            self.shuffle_after(0);
        } else if self.shuffle {
            self.entries.sort_by_key(|e| e.seq);
            self.pos = self.entries.iter().position(|e| *e == cur).unwrap_or(0);
        }
        self.shuffle = on;
    }

    fn max_seq(&self) -> u64 {
        self.entries.iter().map(|e| e.seq).max().map_or(0, |m| m + 1)
    }

    /// Adds to the end of the queue.
    pub fn append(&mut self, ids: &[i64]) {
        let base = self.max_seq();
        self.entries.extend(ids.iter().enumerate().map(|(i, &id)| Entry { id, seq: base + i as u64 }));
    }

    /// "Play next": inserts right after the current track (also in the unshuffled order).
    pub fn insert_next(&mut self, ids: &[i64]) {
        if self.entries.is_empty() {
            self.set(ids, 0, self.shuffle);
            return;
        }
        let k = ids.len() as u64;
        let cur_seq = self.entries[self.pos].seq;
        for e in &mut self.entries {
            if e.seq > cur_seq {
                e.seq += k;
            }
        }
        let at = self.pos + 1;
        for (i, &id) in ids.iter().enumerate() {
            self.entries.insert(at + i, Entry { id, seq: cur_seq + 1 + i as u64 });
        }
    }

    /// Removes the entry at `index` (play order). Returns true if the current track was removed.
    pub fn remove(&mut self, index: usize) -> bool {
        if index >= self.entries.len() {
            return false;
        }
        self.entries.remove(index);
        let was_current = index == self.pos;
        if index < self.pos {
            self.pos -= 1;
        }
        if self.pos >= self.entries.len() {
            self.pos = self.entries.len().saturating_sub(1);
        }
        was_current
    }

    pub fn move_item(&mut self, from: usize, to: usize) {
        let n = self.entries.len();
        if from >= n || to >= n || from == to {
            return;
        }
        let cur = self.entries[self.pos];
        let e = self.entries.remove(from);
        self.entries.insert(to, e);
        self.pos = self.entries.iter().position(|x| *x == cur).unwrap_or(0);
        if !self.shuffle {
            for (i, e) in self.entries.iter_mut().enumerate() {
                e.seq = i as u64;
            }
        }
    }

    pub fn clear(&mut self) {
        self.entries.clear();
        self.pos = 0;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn q(ids: &[i64]) -> Queue {
        let mut q = Queue::with_seed(42);
        q.set(ids, 0, false);
        q
    }

    #[test]
    fn linear_play_and_end() {
        let mut q = q(&[1, 2, 3]);
        assert_eq!(q.current(), Some(1));
        assert_eq!(q.advance_auto(), Some(2));
        assert_eq!(q.advance_auto(), Some(3));
        assert_eq!(q.peek_auto_next(), None);
        assert_eq!(q.advance_auto(), None);
        assert_eq!(q.current(), Some(3));
    }

    #[test]
    fn repeat_modes() {
        let mut q = q(&[1, 2]);
        q.set_repeat(Repeat::One);
        assert_eq!(q.advance_auto(), Some(1));
        assert_eq!(q.next_track(), Some(2), "next button leaves repeat-one");
        q.set_repeat(Repeat::All);
        assert_eq!(q.advance_auto(), Some(1));
        assert_eq!(q.prev_track(), Some(2));
        q.set_repeat(Repeat::Off);
        assert_eq!(q.next_track(), None);
    }

    #[test]
    fn shuffle_keeps_current_first_and_unshuffle_restores() {
        let ids: Vec<i64> = (1..=50).collect();
        let mut q = Queue::with_seed(7);
        q.set(&ids, 9, false);
        q.set_shuffle(true);
        assert_eq!(q.current(), Some(10));
        assert_eq!(q.pos(), Some(0));
        let mut sorted = q.ids();
        assert_ne!(sorted, ids, "order changed");
        sorted.sort();
        assert_eq!(sorted, ids, "same tracks");
        q.advance_auto();
        let now = q.current();
        q.set_shuffle(false);
        assert_eq!(q.ids(), ids);
        assert_eq!(q.current(), now);
    }

    #[test]
    fn insert_next_and_append_survive_unshuffle() {
        let mut q = q(&[1, 2, 3]);
        q.set_shuffle(true);
        q.insert_next(&[9, 8]);
        assert_eq!(&q.ids()[..3], &[1, 9, 8]);
        q.append(&[7]);
        q.set_shuffle(false);
        assert_eq!(q.ids(), vec![1, 9, 8, 2, 3, 7]);
    }

    #[test]
    fn remove_and_move_track_current() {
        let mut q = q(&[1, 2, 3, 4]);
        q.jump(2);
        assert!(!q.remove(0));
        assert_eq!(q.current(), Some(3));
        assert!(q.remove(1), "removing the current one");
        assert_eq!(q.current(), Some(4));
        q.set(&[1, 2, 3, 4], 1, false);
        q.move_item(1, 3);
        assert_eq!(q.ids(), vec![1, 3, 4, 2]);
        assert_eq!(q.current(), Some(2));
        q.remove(3);
        assert_eq!(q.current(), Some(4));
        q.clear();
        assert_eq!(q.current(), None);
        assert_eq!(q.next_track(), None);
    }

    #[test]
    fn serde_roundtrip_keeps_state() {
        let mut q = q(&[5, 6, 7]);
        q.jump(1);
        q.set_repeat(Repeat::All);
        let s = serde_json::to_string(&q).unwrap();
        let back: Queue = serde_json::from_str(&s).unwrap();
        assert_eq!(back.ids(), vec![5, 6, 7]);
        assert_eq!(back.current(), Some(6));
        assert_eq!(back.repeat(), Repeat::All);
    }
}
