use std::collections::{BTreeMap, HashSet};

use scraper::{ElementRef, Html, Selector};

use crate::html_v1::HtmlNodeV1;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Combinator {
    Descendant,
    Child,
    AdjacentSibling,
    GeneralSibling,
}

impl Combinator {
    fn as_str(self) -> &'static str {
        match self {
            Combinator::Descendant => " ",
            Combinator::Child => " > ",
            Combinator::AdjacentSibling => " + ",
            Combinator::GeneralSibling => " ~ ",
        }
    }
}

#[derive(Debug, Clone)]
enum CompoundFilter {
    Contains(String),
    Eq(isize),
}

enum CompiledBranch {
    NativeTail {
        selector: Selector,
        filters: Vec<CompoundFilter>,
    },
    Segmented(Vec<(Option<Combinator>, Selector, Vec<CompoundFilter>)>),
}

pub(crate) fn query_parsed_doc(doc: &Html, selector: &str) -> Vec<HtmlNodeV1> {
    if !selector.contains(":contains(") && !selector.contains(":eq(") {
        let Ok(parsed) = Selector::parse(selector) else {
            return Vec::new();
        };
        return doc.select(&parsed).map(element_to_node).collect();
    }

    let Ok(branches) = split_top_level_commas(selector) else {
        return Vec::new();
    };
    let mut compiled = Vec::with_capacity(branches.len());
    for branch in branches {
        let Ok(parsed) = compile_branch(branch) else {
            return Vec::new();
        };
        compiled.push(parsed);
    }

    if compiled.len() == 1 {
        return eval_compiled_branch(doc, &compiled[0])
            .into_iter()
            .map(element_to_node)
            .collect();
    }

    let mut seen = HashSet::new();
    let mut results = Vec::new();
    for branch in &compiled {
        for el in eval_compiled_branch(doc, branch) {
            if seen.insert(el.id()) {
                results.push(element_to_node(el));
            }
        }
    }
    results
}

fn element_to_node(el: ElementRef<'_>) -> HtmlNodeV1 {
    let mut attrs = BTreeMap::new();
    for (k, v) in el.value().attrs() {
        attrs.insert(k.to_string(), v.to_string());
    }
    HtmlNodeV1 {
        text: el.text().collect(),
        html: el.html(),
        attrs,
    }
}

fn advance_delimiters(
    ch: char,
    in_quote: &mut Option<char>,
    escaped: &mut bool,
    bracket_depth: &mut usize,
    paren_depth: &mut usize,
) {
    if let Some(q) = *in_quote {
        if *escaped {
            *escaped = false;
        } else if ch == '\\' {
            *escaped = true;
        } else if ch == q {
            *in_quote = None;
        }
        return;
    }
    match ch {
        '"' | '\'' => *in_quote = Some(ch),
        '[' => *bracket_depth += 1,
        ']' => *bracket_depth = bracket_depth.saturating_sub(1),
        '(' => *paren_depth += 1,
        ')' => *paren_depth = paren_depth.saturating_sub(1),
        _ => {}
    }
}

fn split_top_level_commas(input: &str) -> Result<Vec<&str>, ()> {
    let mut parts = Vec::new();
    let (mut start, mut in_quote, mut escaped, mut b_depth, mut p_depth) =
        (0usize, None, false, 0usize, 0usize);

    for (idx, ch) in input.char_indices() {
        if ch == ',' && in_quote.is_none() && b_depth == 0 && p_depth == 0 {
            let piece = input[start..idx].trim();
            if piece.is_empty() {
                return Err(());
            }
            parts.push(piece);
            start = idx + 1;
        } else {
            advance_delimiters(ch, &mut in_quote, &mut escaped, &mut b_depth, &mut p_depth);
        }
    }
    if in_quote.is_some() || b_depth != 0 || p_depth != 0 {
        return Err(());
    }
    let tail = input[start..].trim();
    if tail.is_empty() {
        return Err(());
    }
    parts.push(tail);
    Ok(parts)
}

fn split_combinators(branch: &str) -> Result<Vec<(Option<Combinator>, &str)>, ()> {
    let mut out = Vec::new();
    let (mut seg_start, mut pending) = (0usize, None);
    let (mut in_quote, mut escaped, mut b_depth, mut p_depth) = (None, false, 0usize, 0usize);

    for (idx, ch) in branch.char_indices() {
        if in_quote.is_none() && b_depth == 0 && p_depth == 0 {
            let explicit = match ch {
                '>' => Some(Combinator::Child),
                '+' => Some(Combinator::AdjacentSibling),
                '~' => Some(Combinator::GeneralSibling),
                _ => None,
            };
            if let Some(comb) = explicit {
                let seg = branch[seg_start..idx].trim();
                if seg.is_empty() {
                    if out.is_empty() || !matches!(pending, Some(Combinator::Descendant)) {
                        return Err(());
                    }
                } else {
                    out.push((pending.take(), seg));
                }
                pending = Some(comb);
                seg_start = idx + ch.len_utf8();
                continue;
            }
            if ch.is_ascii_whitespace() {
                let seg = branch[seg_start..idx].trim();
                if !seg.is_empty() {
                    out.push((pending.take(), seg));
                    pending = Some(Combinator::Descendant);
                }
                seg_start = idx + ch.len_utf8();
                continue;
            }
        }
        advance_delimiters(ch, &mut in_quote, &mut escaped, &mut b_depth, &mut p_depth);
    }
    if in_quote.is_some() || b_depth != 0 || p_depth != 0 {
        return Err(());
    }
    let tail = branch[seg_start..].trim();
    if tail.is_empty() {
        return Err(());
    }
    out.push((pending.take(), tail));
    Ok(out)
}

fn compile_branch(branch: &str) -> Result<CompiledBranch, ()> {
    let raw_segments = split_combinators(branch)?;
    let mut parsed_raw = Vec::with_capacity(raw_segments.len());
    for (comb, raw) in raw_segments {
        let (css, filters) = split_compound_filters(raw)?;
        parsed_raw.push((comb, css, filters));
    }
    let prior_have_no_filters = parsed_raw[..parsed_raw.len() - 1]
        .iter()
        .all(|(_, _, f)| f.is_empty());
    if prior_have_no_filters {
        let mut combined = String::new();
        for (comb, css, _) in &parsed_raw {
            if let Some(c) = comb {
                combined.push_str(c.as_str());
            }
            combined.push_str(css);
        }
        let filters = parsed_raw.pop().map(|(_, _, f)| f).unwrap_or_default();
        let selector = Selector::parse(&combined).map_err(|_| ())?;
        return Ok(CompiledBranch::NativeTail { selector, filters });
    }

    let mut segments = Vec::with_capacity(parsed_raw.len());
    for (comb, css, filters) in parsed_raw {
        let sel = Selector::parse(&css).map_err(|_| ())?;
        segments.push((comb, sel, filters));
    }
    Ok(CompiledBranch::Segmented(segments))
}

fn split_compound_filters(raw: &str) -> Result<(String, Vec<CompoundFilter>), ()> {
    let mut base_css = String::with_capacity(raw.len());
    let mut filters = Vec::new();
    let (mut in_quote, mut escaped, mut b_depth, mut p_depth, mut idx) =
        (None, false, 0usize, 0usize, 0usize);

    while idx < raw.len() {
        let rest = &raw[idx..];
        if in_quote.is_none() && b_depth == 0 && p_depth == 0 {
            if let Some(after) = rest.strip_prefix(":contains(") {
                let (needle, consumed) = parse_contains_arg(after)?;
                filters.push(CompoundFilter::Contains(needle));
                idx += ":contains(".len() + consumed;
                continue;
            }
            if let Some(after) = rest.strip_prefix(":eq(") {
                let end = after.find(')').ok_or(())?;
                let n = after[..end].trim().parse::<isize>().map_err(|_| ())?;
                filters.push(CompoundFilter::Eq(n));
                idx += ":eq(".len() + end + 1;
                continue;
            }
        }
        let ch = rest.chars().next().ok_or(())?;
        base_css.push(ch);
        advance_delimiters(ch, &mut in_quote, &mut escaped, &mut b_depth, &mut p_depth);
        idx += ch.len_utf8();
    }

    let trimmed = base_css.trim();
    let effective = if trimmed.is_empty() { "*" } else { trimmed };
    Ok((effective.to_string(), filters))
}

fn parse_contains_arg(after_open: &str) -> Result<(String, usize), ()> {
    let trimmed = after_open.trim_start();
    let ws_prefix = after_open.len() - trimmed.len();
    if let Some(q) = trimmed.chars().next().filter(|&c| c == '"' || c == '\'') {
        let (mut out, mut escaped) = (String::new(), false);
        let inner = &trimmed[1..];
        for (i, ch) in inner.char_indices() {
            if escaped {
                out.push(ch);
                escaped = false;
            } else if ch == '\\' {
                escaped = true;
            } else if ch == q {
                let rest = &inner[i + 1..];
                let rest_trim = rest.trim_start();
                if !rest_trim.starts_with(')') {
                    return Err(());
                }
                return Ok((out, ws_prefix + 1 + i + 1 + (rest.len() - rest_trim.len()) + 1));
            } else {
                out.push(ch);
            }
        }
        return Err(());
    }
    let mut depth = 1usize;
    for (i, ch) in after_open.char_indices() {
        match ch {
            '(' => depth += 1,
            ')' => {
                depth -= 1;
                if depth == 0 {
                    let val = after_open[..i].trim().to_string();
                    return if val.is_empty() { Err(()) } else { Ok((val, i + 1)) };
                }
            }
            _ => {}
        }
    }
    Err(())
}

fn eval_compiled_branch<'a>(doc: &'a Html, branch: &CompiledBranch) -> Vec<ElementRef<'a>> {
    match branch {
        CompiledBranch::NativeTail { selector, filters } => {
            if let [CompoundFilter::Eq(n)] = filters.as_slice() {
                if *n >= 0 {
                    return doc.select(selector).nth(*n as usize).into_iter().collect();
                }
            }
            if let [CompoundFilter::Contains(needle), CompoundFilter::Eq(n)] = filters.as_slice() {
                if *n >= 0 {
                    return doc
                        .select(selector)
                        .filter(|el| element_contains(el, needle))
                        .nth(*n as usize)
                        .into_iter()
                        .collect();
                }
            }
            let mut nodes: Vec<ElementRef<'a>> = doc.select(selector).collect();
            apply_filters(&mut nodes, filters);
            nodes
        }
        CompiledBranch::Segmented(segments) => {
            let Some((_, first_sel, first_filters)) = segments.first() else {
                return Vec::new();
            };
            let mut current: Vec<ElementRef<'a>> = doc.select(first_sel).collect();
            apply_filters(&mut current, first_filters);
            for (comb, sel, filters) in &segments[1..] {
                if current.is_empty() {
                    break;
                }
                let Some(c) = comb else {
                    return Vec::new();
                };
                current = step_combinator(current, *c, sel);
                apply_filters(&mut current, filters);
            }
            current
        }
    }
}

fn step_combinator<'a>(
    parents: Vec<ElementRef<'a>>,
    comb: Combinator,
    base: &Selector,
) -> Vec<ElementRef<'a>> {
    let mut seen = HashSet::new();
    let mut out = Vec::new();

    match comb {
        Combinator::Child => {
            for parent in parents {
                for child in parent.children().filter_map(ElementRef::wrap) {
                    if base.matches(&child) && seen.insert(child.id()) {
                        out.push(child);
                    }
                }
            }
        }
        Combinator::Descendant => {
            let mut visited = HashSet::new();
            for anc in parents {
                if visited.contains(&anc.id()) {
                    continue;
                }
                for desc in anc.descendants().skip(1) {
                    if visited.insert(desc.id()) {
                        if let Some(el) = ElementRef::wrap(desc) {
                            if base.matches(&el) && seen.insert(el.id()) {
                                out.push(el);
                            }
                        }
                    }
                }
            }
        }
        Combinator::AdjacentSibling => {
            for prev in parents {
                if let Some(next) = prev.next_siblings().filter_map(ElementRef::wrap).next() {
                    if base.matches(&next) && seen.insert(next.id()) {
                        out.push(next);
                    }
                }
            }
        }
        Combinator::GeneralSibling => {
            for prev in parents {
                for sib in prev.next_siblings().filter_map(ElementRef::wrap) {
                    if base.matches(&sib) && seen.insert(sib.id()) {
                        out.push(sib);
                    }
                }
            }
        }
    }
    out
}

fn apply_filters(nodes: &mut Vec<ElementRef<'_>>, filters: &[CompoundFilter]) {
    for filter in filters {
        match filter {
            CompoundFilter::Contains(needle) => nodes.retain(|el| element_contains(el, needle)),
            CompoundFilter::Eq(idx) => {
                let resolved = if *idx >= 0 { *idx } else { nodes.len() as isize + *idx };
                if resolved >= 0 && (resolved as usize) < nodes.len() {
                    let chosen = nodes.swap_remove(resolved as usize);
                    nodes.clear();
                    nodes.push(chosen);
                } else {
                    nodes.clear();
                }
            }
        }
    }
}

fn element_contains(el: &ElementRef<'_>, needle: &str) -> bool {
    if needle.is_empty() {
        return true;
    }
    let mut chunks = 0usize;
    for part in el.text() {
        chunks += 1;
        if part.contains(needle) {
            return true;
        }
    }
    chunks > 1 && el.text().collect::<String>().contains(needle)
}
