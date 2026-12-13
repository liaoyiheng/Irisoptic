use std::sync::LazyLock;

const FIRST_HAN: u32 = 0x4e00;
const LAST_HAN: u32 = 0x9fff;
const TABLE_LEN: usize = (LAST_HAN - FIRST_HAN + 1) as usize * 2;
const DATA: &[u8] = include_bytes!("pinyin.bin");
static SYLLABLES: LazyLock<Vec<&str>> = LazyLock::new(|| {
    std::str::from_utf8(&DATA[TABLE_LEN..])
        .expect("Pinyin syllable table")
        .lines()
        .collect()
});

// Prefer established readings for title words, then fall back to the ICU/CLDR
// reading for individual Han characters. Keep longest terms first.
const WORDS: &[(&str, &[&str])] = &[
    ("银行家", &["yin", "hang", "jia"]),
    ("銀行家", &["yin", "hang", "jia"]),
    ("重庆", &["chong", "qing"]),
    ("重慶", &["chong", "qing"]),
    ("重生", &["chong", "sheng"]),
    ("重返", &["chong", "fan"]),
    ("重启", &["chong", "qi"]),
    ("重啟", &["chong", "qi"]),
    ("长安", &["chang", "an"]),
    ("長安", &["chang", "an"]),
    ("长城", &["chang", "cheng"]),
    ("長城", &["chang", "cheng"]),
    ("音乐", &["yin", "yue"]),
    ("音樂", &["yin", "yue"]),
    ("乐队", &["yue", "dui"]),
    ("樂隊", &["yue", "dui"]),
    ("银行", &["yin", "hang"]),
    ("銀行", &["yin", "hang"]),
    ("西行", &["xi", "xing"]),
    ("同行", &["tong", "xing"]),
    ("秘鲁", &["bi", "lu"]),
    ("秘魯", &["bi", "lu"]),
    ("朝阳", &["chao", "yang"]),
    ("朝陽", &["chao", "yang"]),
    ("单于", &["chan", "yu"]),
    ("單于", &["chan", "yu"]),
    ("区区", &["qu", "qu"]),
    ("區區", &["qu", "qu"]),
    ("还珠", &["huan", "zhu"]),
    ("還珠", &["huan", "zhu"]),
    ("还乡", &["huan", "xiang"]),
    ("還鄉", &["huan", "xiang"]),
    ("着陆", &["zhuo", "lu"]),
    ("著陸", &["zhuo", "lu"]),
    ("少年", &["shao", "nian"]),
    ("少林", &["shao", "lin"]),
    ("厦门", &["xia", "men"]),
    ("廈門", &["xia", "men"]),
];

fn syllable(ch: char) -> Option<&'static str> {
    let code = ch as u32;
    if !(FIRST_HAN..=LAST_HAN).contains(&code) {
        return None;
    }
    let index = (code - FIRST_HAN) as usize * 2;
    let ordinal = u16::from_le_bytes([DATA[index], DATA[index + 1]]);
    SYLLABLES.get(usize::from(ordinal.checked_sub(1)?)).copied()
}

pub(crate) fn readings(mut text: &str) -> Option<(String, String)> {
    let mut full = String::new();
    let mut initials = String::new();
    let mut has_han = false;
    while let Some(ch) = text.chars().next() {
        if let Some((word, parts)) = WORDS.iter().find(|(word, _)| text.starts_with(word)) {
            for part in *parts {
                append(part, &mut full, &mut initials);
            }
            text = &text[word.len()..];
            has_han = true;
            continue;
        }
        text = &text[ch.len_utf8()..];
        if let Some(part) = syllable(ch) {
            append(part, &mut full, &mut initials);
            has_han = true;
        } else if ch.is_ascii_alphanumeric() {
            full.push(ch);
            initials.push(ch);
        } else if ch != ' ' {
            return None;
        }
    }
    has_han.then_some((full, initials))
}

fn append(part: &str, full: &mut String, initials: &mut String) {
    full.push_str(part);
    initials.push(part.as_bytes()[0] as char);
}
