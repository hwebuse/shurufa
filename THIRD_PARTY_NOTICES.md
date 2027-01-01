# Third-Party Notices

Shurufa is licensed under the **Apache License 2.0** (`LICENSE`).
The bundled offline dictionary assets and conversion tables are derived from the following open-source projects, all under licenses compatible with Apache-2.0:

1. **KyleBing/rime-wubi86-jidian** (`wubi86_jidian.dict.yaml`)
   - Source: https://github.com/KyleBing/rime-wubi86-jidian
   - License: **MIT License**
   - Usage: 86 Wubi code mappings and reverse lookup hints in `app/src/main/assets/base_dict.db`.

2. **mozillazg/pinyin-data** (`pinyin.txt`)
   - Source: https://github.com/mozillazg/pinyin-data
   - License: **MIT License**
   - Usage: Single-character Mandarin Pinyin readings in `app/src/main/assets/base_dict.db`.

3. **mozillazg/phrase-pinyin-data** (`pinyin.txt`)
   - Source: https://github.com/mozillazg/phrase-pinyin-data
   - License: **MIT License**
   - Usage: Accurate phrase-level Mandarin Pinyin readings (including polyphonic disambiguation) in `app/src/main/assets/base_dict.db`.

4. **fxsjy/jieba** (`jieba/dict.txt`)
   - Source: https://github.com/fxsjy/jieba
   - License: **MIT License**
   - Usage: Open-source Mandarin word frequency weights used to rank Pinyin & Wubi candidates in `app/src/main/assets/base_dict.db`.

5. **BYVoid/OpenCC** (`data/dictionary/STPhrases.txt`, `data/dictionary/STCharacters.txt`)
   - Source: https://github.com/BYVoid/OpenCC
   - License: **Apache License 2.0**
   - Usage: Phrase-level Simplified-to-Traditional Chinese conversion tables bundled unmodified in `app/src/main/assets/opencc/`.

6. **unicode-org/cldr-json** (`cldr-annotations-full/annotations/zh/annotations.json`, `cldr-annotations-derived-full/annotationsDerived/zh/annotations.json`)
   - Source: https://github.com/unicode-org/cldr-json
   - License: **Unicode License v3** (Copyright © 2015–2024 Unicode, Inc.)
   - Usage: Official Chinese Emoji names, search keywords, and country/region flag annotations compiled into the `emoji_map` table in `app/src/main/assets/base_dict.db`.

> Note: `scripts/build_dict.py` also supports optional local import of custom Rime `.dict.yaml` files (e.g., `iDvel/rime-ice`, which is GPL-3.0) via `--wubi-yaml` and `--pinyin-yaml`. Such GPL-3.0 data is **not** bundled in this repository or its official release APKs.
