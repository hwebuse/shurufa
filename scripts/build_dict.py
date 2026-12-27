#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Shurufa 离线基础词库与 OpenCC 词典构建脚本。

默认使用与 Apache-2.0 完全兼容的开源词源（MIT / Apache-2.0）：
  - 86五笔: KyleBing/rime-wubi86-jidian (MIT)
  - 单字拼音: mozillazg/pinyin-data (MIT)
  - 词组拼音: mozillazg/phrase-pinyin-data (MIT)
  - 词频权重: fxsjy/jieba dict.txt (MIT)
  - 简繁转换: BYVoid/OpenCC STPhrases.txt + STCharacters.txt (Apache-2.0)

同时支持通过 --wubi-yaml / --pinyin-yaml 导入本地任意 Rime .dict.yaml 词表
（例如个人本地自用的 iDvel/rime-ice 雾凇拼音词表）。

输出：
  - app/src/main/assets/base_dict.db
  - app/src/main/assets/opencc/STPhrases.txt
  - app/src/main/assets/opencc/STCharacters.txt
"""

from __future__ import annotations

import argparse
import collections
import datetime
import pathlib
import re
import sqlite3
import sys
import unicodedata
import urllib.request

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
RAW_DIR = REPO_ROOT / "scripts" / "raw_dicts"
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"
DEFAULT_DB_PATH = ASSETS_DIR / "base_dict.db"
OPENCC_OUT_DIR = ASSETS_DIR / "opencc"

URLS = {
    "wubi86_jidian.dict.yaml": "https://raw.githubusercontent.com/KyleBing/rime-wubi86-jidian/master/wubi86_jidian.dict.yaml",
    "pinyin_chars.txt": "https://raw.githubusercontent.com/mozillazg/pinyin-data/master/pinyin.txt",
    "pinyin_phrases.txt": "https://raw.githubusercontent.com/mozillazg/phrase-pinyin-data/master/pinyin.txt",
    "jieba_dict.txt": "https://raw.githubusercontent.com/fxsjy/jieba/master/jieba/dict.txt",
    "STPhrases.txt": "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STPhrases.txt",
    "STCharacters.txt": "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STCharacters.txt",
}

WUBI_LEVEL1_SHORT = {
    "a": "工", "b": "了", "c": "以", "d": "在", "e": "有",
    "f": "地", "g": "一", "h": "上", "i": "不", "j": "是",
    "k": "中", "l": "国", "m": "同", "n": "民", "o": "为",
    "p": "这", "q": "我", "r": "的", "s": "要", "t": "和",
    "u": "产", "v": "发", "w": "人", "x": "经", "y": "主",
}

UMLAUT_MAP = str.maketrans({
    "ü": "v", "ǖ": "v", "ǘ": "v", "ǚ": "v", "ǜ": "v",
    "Ü": "v", "Ǖ": "v", "Ǘ": "v", "Ǚ": "v", "Ǜ": "v",
    "ê": "e", "ế": "e", "ề": "e", "ḿ": "m", "ń": "n", "ň": "n", "ǹ": "n",
})

HAN_ONLY_RE = re.compile(r"^[\u3400-\u4dbf\u4e00-\u9fff]+$")
ASCII_ALPHA_RE = re.compile(r"^[a-z]+$")


def download_if_missing(filename: str, url: str) -> pathlib.Path:
    RAW_DIR.mkdir(parents=True, exist_ok=True)
    target = RAW_DIR / filename
    if target.exists() and target.stat().st_size > 100:
        print(f"[cache] {filename} ({target.stat().st_size:,} bytes)")
        return target
    print(f"[fetch] {url}")
    req = urllib.request.Request(url, headers={"User-Agent": "ShurufaDictBuilder/1.0"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        data = resp.read()
    target.write_bytes(data)
    print(f"[saved] {target} ({len(data):,} bytes)")
    return target


def strip_tone(syllable: str) -> str:
    s = syllable.strip().lower().translate(UMLAUT_MAP)
    s = unicodedata.normalize("NFD", s)
    s = "".join(ch for ch in s if unicodedata.category(ch) != "Mn")
    s = re.sub(r"[^a-z]", "", s)
    return s


def parse_rime_dict_yaml(path: pathlib.Path, max_len: int = 8) -> list[tuple[str, str, int]]:
    """解析标准 Rime .dict.yaml，返回 (code, word, weight)。"""
    entries: list[tuple[str, str, int]] = []
    in_body = False
    with path.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            raw = line.strip()
            if not in_body:
                if raw == "...":
                    in_body = True
                continue
            if not raw or raw.startswith("#"):
                continue
            parts = line.rstrip("\r\n").split("\t")
            if len(parts) < 2:
                continue
            word = parts[0].strip()
            code_raw = parts[1].strip().lower()
            if not word or len(word) > max_len or not code_raw:
                continue
            weight = 0
            if len(parts) >= 3:
                w_str = parts[2].strip().rstrip("%")
                if w_str.isdigit():
                    weight = int(w_str)
            entries.append((code_raw, word, weight))
    return entries


def parse_jieba_freq(path: pathlib.Path) -> dict[str, int]:
    freqs: dict[str, int] = {}
    with path.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            parts = line.strip().split()
            if len(parts) >= 2 and parts[1].isdigit():
                word = parts[0]
                if HAN_ONLY_RE.match(word):
                    freqs[word] = max(freqs.get(word, 0), int(parts[1]))
    return freqs


def parse_char_pinyin(path: pathlib.Path) -> dict[str, list[str]]:
    """解析 mozillazg/pinyin-data 格式: U+4E2D: zhōng,zhòng  # 中"""
    char_map: dict[str, list[str]] = {}
    line_re = re.compile(r"^U\+([0-9A-Fa-f]+):\s*([^#]+)")
    with path.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            m = line_re.match(line.strip())
            if not m:
                continue
            cp = int(m.group(1), 16)
            ch = chr(cp)
            readings: list[str] = []
            for item in m.group(2).split(","):
                syl = strip_tone(item)
                if syl and ASCII_ALPHA_RE.match(syl) and syl not in readings:
                    readings.append(syl)
            if readings:
                char_map[ch] = readings
    return char_map


def parse_phrase_pinyin(path: pathlib.Path) -> dict[str, list[str]]:
    """解析 mozillazg/phrase-pinyin-data 格式: 中国: zhōng guó"""
    phrase_map: dict[str, list[str]] = {}
    with path.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            s = line.strip()
            if not s or s.startswith("#") or ":" not in s:
                continue
            if "#" in s:
                s = s.split("#", 1)[0].strip()
            word, py_raw = s.split(":", 1)
            word = word.strip()
            if not word or len(word) < 2 or not HAN_ONLY_RE.match(word):
                continue
            syls = [strip_tone(tok) for tok in py_raw.strip().split()]
            if len(syls) == len(word) and all(syl and ASCII_ALPHA_RE.match(syl) for syl in syls):
                phrase_map[word] = syls
    return phrase_map


def build_wubi_entries(
    wubi_yaml_path: pathlib.Path,
    jieba_freqs: dict[str, int],
    max_entries: int | None,
) -> tuple[list[tuple[str, str, int]], dict[str, tuple[str, str]]]:
    raw_entries = parse_rime_dict_yaml(wubi_yaml_path, max_len=8)
    print(f"[wubi] parsed {len(raw_entries):,} raw rows from {wubi_yaml_path.name}")

    # 去重并融合 jieba 词频提升排序自然度
    dedup: dict[tuple[str, str], int] = {}
    for code, word, orig_w in raw_entries:
        if not ASCII_ALPHA_RE.match(code) or len(code) > 4:
            continue
        if not HAN_ONLY_RE.match(word):
            continue
        jfreq = jieba_freqs.get(word, 0)
        # 严格尊重极点五笔原始同码排序权重，仅用 jieba 词频打破平局
        base = orig_w if orig_w > 0 else 1
        score = base * 1000 + min(jfreq, 999)
        # 一级简码 25 字强制置顶
        if len(code) == 1 and WUBI_LEVEL1_SHORT.get(code) == word:
            score = max(score, 100_000_000)
        key = (code, word)
        if score > dedup.get(key, -1):
            dedup[key] = score

    # 确保 25 个一级简码全存在
    for code, ch in WUBI_LEVEL1_SHORT.items():
        dedup[(code, ch)] = max(dedup.get((code, ch), 0), 100_000_000)

    # 先构建全量 wubi_reverse (shortest code + longest full_code)
    best_short: dict[str, tuple[str, int]] = {}
    best_full: dict[str, tuple[str, int]] = {}
    for (code, word), score in dedup.items():
        cur_s = best_short.get(word)
        if cur_s is None or (len(code), -score) < (len(cur_s[0]), -cur_s[1]):
            best_short[word] = (code, score)
        cur_f = best_full.get(word)
        if cur_f is None or (len(code), score) > (len(cur_f[0]), cur_f[1]):
            best_full[word] = (code, score)

    reverse_map: dict[str, tuple[str, str]] = {}
    for word, (short_code, _) in best_short.items():
        full_code = best_full[word][0]
        reverse_map[word] = (short_code, full_code)

    # 精简模式：保留全部单字 + 一级/二级简码 + 高权重词组，保证小体积与高命中率
    if max_entries is not None and len(dedup) > max_entries:
        must_keep: list[tuple[str, str, int]] = []
        others: list[tuple[str, str, int]] = []
        for (code, word), score in dedup.items():
            if len(word) == 1 or len(code) <= 2 or (len(code) == 1 and WUBI_LEVEL1_SHORT.get(code) == word):
                must_keep.append((code, word, score))
            else:
                others.append((code, word, score))
        others.sort(key=lambda x: (-x[2], len(x[1]), x[0]))
        remaining = max(0, max_entries - len(must_keep))
        entries = must_keep + others[:remaining]
    else:
        entries = [(c, w, s) for (c, w), s in dedup.items()]

    entries.sort(key=lambda x: (x[0], -x[2], x[1]))
    # 将 reverse_map 限定到单字和保留词（但至少保留全部单字以便自造词）
    kept_words = {w for _, w, _ in entries}
    filtered_reverse = {w: v for w, v in reverse_map.items() if len(w) == 1 or w in kept_words}
    print(f"[wubi] kept {len(entries):,} rows, {len(filtered_reverse):,} reverse entries")
    return entries, filtered_reverse


def build_pinyin_entries(
    char_py_map: dict[str, list[str]],
    phrase_py_map: dict[str, list[str]],
    jieba_freqs: dict[str, int],
    common_chars: set[str],
    pinyin_yaml_path: pathlib.Path | None,
    max_phrases: int | None,
) -> list[tuple[str, str, str, str, int]]:
    dedup: dict[tuple[str, str], tuple[str, str, int]] = {}

    if pinyin_yaml_path is not None:
        raw_rows = parse_rime_dict_yaml(pinyin_yaml_path, max_len=8)
        print(f"[pinyin] importing Rime yaml {pinyin_yaml_path.name}: {len(raw_rows):,} rows")
        for code_raw, word, weight in raw_rows:
            if not HAN_ONLY_RE.match(word):
                continue
            syls = [strip_tone(t) for t in code_raw.split()]
            if not syls or not all(ASCII_ALPHA_RE.match(s) for s in syls):
                continue
            code = "".join(syls)
            abbr = "".join(s[0] for s in syls)
            syllables = " ".join(syls)
            score = weight if weight > 0 else max(10, jieba_freqs.get(word, 0))
            prev = dedup.get((code, word))
            if prev is None or score > prev[2]:
                dedup[(code, word)] = (abbr, syllables, score)
    else:
        # 1. 单字（来自常用字集 ∪ jieba 单字，覆盖全部分常用与次常用汉字）
        all_chars = {w for w in common_chars if len(w) == 1} | {w for w in jieba_freqs if len(w) == 1}
        for ch in all_chars:
            readings = char_py_map.get(ch)
            if not readings:
                continue
            base_freq = jieba_freqs.get(ch, 50)
            for idx, syl in enumerate(readings):
                # 主读音保留完整权重，次读音降权
                score = max(10, int(base_freq * (1.0 if idx == 0 else 0.45)))
                dedup[(syl, ch)] = (syl[0], syl, score)

        # 2. 词组（融合 jieba 高频词 + 五笔常用现代词，确保“输入法/五笔/微信/支付宝”等高频口语词可打）
        phrase_scores: dict[str, int] = {}
        jieba_phrases = [
            (word, freq) for word, freq in jieba_freqs.items()
            if 2 <= len(word) <= 6 and HAN_ONLY_RE.match(word)
        ]
        jieba_phrases.sort(key=lambda x: -x[1])
        if max_phrases is not None:
            jieba_phrases = jieba_phrases[:max_phrases]
        for word, freq in jieba_phrases:
            phrase_scores[word] = max(20, freq)
        for word in common_chars:
            if 2 <= len(word) <= 6 and HAN_ONLY_RE.match(word) and word not in phrase_scores:
                phrase_scores[word] = max(20, jieba_freqs.get(word, 25))

        for word, score in phrase_scores.items():
            syls = phrase_py_map.get(word)
            if not syls:
                fallback: list[str] = []
                ok = True
                for ch in word:
                    rs = char_py_map.get(ch)
                    if not rs:
                        ok = False
                        break
                    fallback.append(rs[0])
                if not ok:
                    continue
                syls = fallback
            code = "".join(syls)
            abbr = "".join(s[0] for s in syls)
            syllables = " ".join(syls)
            prev = dedup.get((code, word))
            if prev is None or score > prev[2]:
                dedup[(code, word)] = (abbr, syllables, score)

    entries = [
        (code, abbr, syllables, word, score)
        for (code, word), (abbr, syllables, score) in dedup.items()
    ]
    entries.sort(key=lambda x: (x[0], -x[4], x[3]))
    print(f"[pinyin] built {len(entries):,} rows")
    return entries


def write_sqlite(
    db_path: pathlib.Path,
    wubi_entries: list[tuple[str, str, int]],
    pinyin_entries: list[tuple[str, str, str, str, int]],
    reverse_map: dict[str, tuple[str, str]],
) -> None:
    db_path.parent.mkdir(parents=True, exist_ok=True)
    if db_path.exists():
        db_path.unlink()

    conn = sqlite3.connect(str(db_path))
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA page_size = 4096")
        cur.execute("PRAGMA journal_mode = DELETE")
        cur.execute("PRAGMA synchronous = OFF")

        cur.execute("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        cur.execute("CREATE TABLE wubi86 (code TEXT NOT NULL, word TEXT NOT NULL, weight INTEGER NOT NULL)")
        cur.execute(
            "CREATE TABLE pinyin ("
            "code TEXT NOT NULL, "
            "abbr TEXT NOT NULL, "
            "syllables TEXT NOT NULL, "
            "word TEXT NOT NULL, "
            "weight INTEGER NOT NULL)"
        )
        cur.execute(
            "CREATE TABLE wubi_reverse ("
            "word TEXT PRIMARY KEY, "
            "code TEXT NOT NULL, "
            "full_code TEXT NOT NULL)"
        )

        cur.executemany("INSERT INTO wubi86 (code, word, weight) VALUES (?, ?, ?)", wubi_entries)
        cur.executemany(
            "INSERT INTO pinyin (code, abbr, syllables, word, weight) VALUES (?, ?, ?, ?, ?)",
            pinyin_entries,
        )
        cur.executemany(
            "INSERT INTO wubi_reverse (word, code, full_code) VALUES (?, ?, ?)",
            [(w, sc, fc) for w, (sc, fc) in sorted(reverse_map.items())],
        )

        cur.execute("CREATE INDEX idx_wubi86_code ON wubi86(code, weight DESC)")
        cur.execute("CREATE INDEX idx_pinyin_code ON pinyin(code, weight DESC)")
        cur.execute("CREATE INDEX idx_pinyin_abbr ON pinyin(abbr, weight DESC)")
        cur.execute("CREATE INDEX idx_pinyin_word ON pinyin(word, weight DESC)")

        meta_rows = [
            ("schema_version", "1"),
            ("built_at", datetime.datetime.now(datetime.timezone.utc).isoformat()),
            ("wubi_count", str(len(wubi_entries))),
            ("pinyin_count", str(len(pinyin_entries))),
            ("reverse_count", str(len(reverse_map))),
        ]
        cur.executemany("INSERT INTO meta (key, value) VALUES (?, ?)", meta_rows)

        # 校验 25 个五笔一级简码首选正确
        for code, expected in WUBI_LEVEL1_SHORT.items():
            row = cur.execute(
                "SELECT word FROM wubi86 WHERE code = ? ORDER BY weight DESC LIMIT 1",
                (code,),
            ).fetchone()
            assert row and row[0] == expected, f"Level-1 short code mismatch: {code} -> {row} != {expected}"

        conn.commit()
        cur.execute("ANALYZE")
        cur.execute("VACUUM")
        conn.commit()
    finally:
        conn.close()

    size_mb = db_path.stat().st_size / (1024 * 1024)
    print(f"[done] SQLite saved: {db_path} ({size_mb:.2f} MB)")


def copy_opencc_assets(st_phrases: pathlib.Path, st_chars: pathlib.Path) -> None:
    OPENCC_OUT_DIR.mkdir(parents=True, exist_ok=True)
    for src, name in [(st_phrases, "STPhrases.txt"), (st_chars, "STCharacters.txt")]:
        dst = OPENCC_OUT_DIR / name
        content = src.read_text(encoding="utf-8")
        # OpenCC 原始词典为 Apache-2.0；若文件头无许可注释则补上来源说明
        if "Apache-2.0" not in content[:300]:
            header = (
                "# Source: https://github.com/BYVoid/OpenCC\n"
                "# License: Apache-2.0\n"
            )
            content = header + content
        dst.write_text(content, encoding="utf-8", newline="\n")
        print(f"[opencc] saved {dst} ({dst.stat().st_size:,} bytes)")


def main() -> int:
    parser = argparse.ArgumentParser(description="Build Shurufa offline base_dict.db and OpenCC assets.")
    parser.add_argument("--wubi-yaml", type=pathlib.Path, default=None, help="自定义 86五笔 Rime .dict.yaml 路径")
    parser.add_argument("--pinyin-yaml", type=pathlib.Path, default=None, help="自定义全拼 Rime .dict.yaml 路径（如 rime-ice）")
    parser.add_argument("--out", type=pathlib.Path, default=DEFAULT_DB_PATH, help="输出 SQLite 文件路径")
    parser.add_argument("--full", action="store_true", help="不限制词条数量，构建完整大词库")
    parser.add_argument("--max-wubi", type=int, default=65000, help="精简模式五笔词条上限")
    parser.add_argument("--max-phrases", type=int, default=42000, help="精简模式拼音多字词上限")
    parser.add_argument("--skip-opencc", action="store_true", help="跳过下载/复制 OpenCC 词典")
    args = parser.parse_args()

    wubi_path = args.wubi_yaml or download_if_missing("wubi86_jidian.dict.yaml", URLS["wubi86_jidian.dict.yaml"])
    jieba_path = download_if_missing("jieba_dict.txt", URLS["jieba_dict.txt"])
    jieba_freqs = parse_jieba_freq(jieba_path)
    print(f"[jieba] loaded {len(jieba_freqs):,} Chinese words with frequency")

    max_wubi = None if args.full else args.max_wubi
    max_phrases = None if args.full else args.max_phrases

    wubi_entries, reverse_map = build_wubi_entries(wubi_path, jieba_freqs, max_wubi)

    if args.pinyin_yaml:
        pinyin_entries = build_pinyin_entries({}, {}, jieba_freqs, set(), args.pinyin_yaml, max_phrases)
    else:
        py_chars_path = download_if_missing("pinyin_chars.txt", URLS["pinyin_chars.txt"])
        py_phrases_path = download_if_missing("pinyin_phrases.txt", URLS["pinyin_phrases.txt"])
        char_py_map = parse_char_pinyin(py_chars_path)
        phrase_py_map = parse_phrase_pinyin(py_phrases_path)
        common_words = {w for _, w, _ in wubi_entries}
        pinyin_entries = build_pinyin_entries(
            char_py_map, phrase_py_map, jieba_freqs, common_words, None, max_phrases
        )

    write_sqlite(args.out, wubi_entries, pinyin_entries, reverse_map)

    if not args.skip_opencc:
        st_phrases = download_if_missing("STPhrases.txt", URLS["STPhrases.txt"])
        st_chars = download_if_missing("STCharacters.txt", URLS["STCharacters.txt"])
        copy_opencc_assets(st_phrases, st_chars)

    return 0


if __name__ == "__main__":
    sys.exit(main())
