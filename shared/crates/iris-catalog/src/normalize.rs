use std::sync::LazyLock;

const DATA: &[u8] = include_bytes!("normalize.bin");

struct Tables {
    expansions: &'static [u8],
    folds: &'static [u8],
    classes: &'static [u8],
    composition: &'static [u8],
    text: &'static [u8],
}

static TABLES: LazyLock<Tables> = LazyLock::new(|| {
    let (expansions, rest) = DATA[16..].split_at(integer(DATA) as usize * 8);
    let (folds, rest) = rest.split_at(integer(&DATA[4..]) as usize * 8);
    let (classes, rest) = rest.split_at(integer(&DATA[8..]) as usize * 5);
    let (composition, text) = rest.split_at(integer(&DATA[12..]) as usize * 12);
    Tables {
        expansions,
        folds,
        classes,
        composition,
        text,
    }
});

fn integer(bytes: &[u8]) -> u32 {
    u32::from_le_bytes(bytes[..4].try_into().expect("Unicode table field"))
}

fn find(
    data: &'static [u8],
    width: usize,
    key: u64,
    read_key: impl Fn(&[u8]) -> u64,
) -> Option<&'static [u8]> {
    let mut lower = 0;
    let mut upper = data.len() / width;
    while lower < upper {
        let middle = lower + (upper - lower) / 2;
        let row = &data[middle * width..(middle + 1) * width];
        match read_key(row).cmp(&key) {
            std::cmp::Ordering::Less => lower = middle + 1,
            std::cmp::Ordering::Equal => return Some(row),
            std::cmp::Ordering::Greater => upper = middle,
        }
    }
    None
}

fn replacement(table: &'static [u8], ch: char) -> Option<&'static str> {
    let row = find(table, 8, ch as u64, |row| integer(row).into())?;
    let text = &TABLES.text[integer(&row[4..]) as usize..];
    Some(std::str::from_utf8(&text[1..1 + text[0] as usize]).expect("Unicode normalization text"))
}

fn category(ch: char) -> u8 {
    find(TABLES.classes, 5, ch as u64, |row| integer(row).into()).map_or(0, |row| row[4])
}

fn compose(first: char, second: char) -> Option<char> {
    let key = ((first as u64) << 21) | second as u64;
    let row = find(TABLES.composition, 12, key, |row| {
        u64::from_le_bytes(row[..8].try_into().expect("Unicode composition key"))
    })?;
    char::from_u32(integer(&row[8..]))
}

pub(crate) fn normalize(text: &str) -> String {
    let mut folded = String::with_capacity(text.len());
    let mut changed = false;
    for ch in compatibility_normalize(text) {
        if let Some(expanded) = replacement(TABLES.folds, ch) {
            folded.push_str(expanded);
            changed = true;
        } else {
            folded.push(ch);
        }
    }
    if changed {
        folded = compatibility_normalize(&folded).into_iter().collect();
    }
    let mut result = String::with_capacity(folded.len());
    let mut space = false;
    for ch in folded.chars() {
        if ch.is_whitespace() || category(ch) == 255 {
            space = !result.is_empty();
        } else {
            if space {
                result.push(' ');
            }
            result.push(ch);
            space = false;
        }
    }
    result
}

fn compatibility_normalize(text: &str) -> Vec<char> {
    let mut decomposed = Vec::with_capacity(text.len());
    for ch in text.chars() {
        match replacement(TABLES.expansions, ch) {
            Some(expanded) => decomposed.extend(expanded.chars().map(tag)),
            None => decomposed.push(tag(ch)),
        }
    }
    for combining in decomposed.split_mut(|(_, class)| *class == 0) {
        combining.sort_by_key(|(_, class)| *class);
    }
    let mut composed = Vec::with_capacity(decomposed.len());
    let mut starter = None;
    let mut previous_class = 0;
    for (ch, class) in decomposed {
        if let Some(index) = starter
            && (previous_class == 0 || previous_class < class)
            && let Some(composite) = compose(composed[index], ch)
        {
            composed[index] = composite;
            continue;
        }
        if class == 0 {
            starter = Some(composed.len());
        }
        composed.push(ch);
        previous_class = class;
    }
    composed
}

fn tag(ch: char) -> (char, u8) {
    let class = category(ch);
    (ch, if class == 255 { 0 } else { class })
}
