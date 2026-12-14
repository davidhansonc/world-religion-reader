#!/usr/bin/env bash
# Download the open lexicons into lexica/ (build_lexicon.py reads them). Re-running skips what is there.
# Public git repositories (anonymous sparse clones), plus CC-CEDICT (mdbg.net) and Unihan (unicode.org).
set -euo pipefail
cd "$(dirname "$0")/.."
L=lexica
mkdir -p "$L"

files() {
  local repo=$1 dir=$2; shift 2
  if [ ! -d "$L/$dir/.git" ]; then
    git clone -q --depth 1 --filter=blob:none --no-checkout "https://github.com/$repo" "$L/$dir"
  fi
  git -C "$L/$dir" sparse-checkout set --no-cone "$@"
  git -C "$L/$dir" checkout -q
}

files quranic-research/lexicon_xml lane '/*.xml'
files sanskrit-lexicon/csl-orig csl-orig /v02/mw/mw.txt /v02/md/md.txt /v02/ap90/ap90.txt
files suttacentral/sc-data sc-data /dictionaries/simple/en/pli2en_ncped.json /dictionaries/simple/en/pli2en_dpd.json \
  /dictionaries/complex/en/pli2en_pts.json /dictionaries/complex/en/pli2en_dppn.json
files translatable-exegetical-tools/Abbott-Smith abbott-smith /abbott-smith.tei.xml
files biblicalhumanities/Dodson-Greek-Lexicon dodson /dodson.xml

# Unihan: the full database from unicode.org (with readings); else the definitions from GitHub.
if [ ! -d "$L/unihan" ]; then
  mkdir -p "$L/unihan.tmp"
  if curl -fsSL --retry 3 -o "$L/unihan.tmp/Unihan.zip" https://www.unicode.org/Public/UCD/latest/ucd/Unihan.zip; then
    unzip -q -o "$L/unihan.tmp/Unihan.zip" -d "$L/unihan.tmp" && rm "$L/unihan.tmp/Unihan.zip"
  else
    git clone -q --depth 1 https://github.com/unicode-org/unihan-database "$L/unihan.git"
    cp "$L"/unihan.git/k{Definition,SimplifiedVariant,TraditionalVariant,Cantonese}.txt "$L/unihan.tmp/"
    rm -rf "$L/unihan.git"
  fi
  mv "$L/unihan.tmp" "$L/unihan"
fi

# CC-CEDICT (CC BY-SA 4.0)
if [ ! -s "$L/cedict_ts.u8" ]; then
  if curl -fsSL --retry 3 -o "$L/cedict.gz" https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz; then
    gunzip -c "$L/cedict.gz" > "$L/cedict_ts.u8" && rm "$L/cedict.gz"
  else
    echo "CC-CEDICT download failed"
  fi
fi
du -sh "$L"/* 2>/dev/null || true
echo "lexica ready"
