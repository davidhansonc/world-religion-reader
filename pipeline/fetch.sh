#!/usr/bin/env bash
# Download the corpora into corpora/ (a few GB unpacked). Re-running skips what is already there.
# Single files (Qur'an and hadith editions, Project Gutenberg texts, avesta.org pages) are fetched
# during the build through net.py and cached in corpora/cache.
set -euo pipefail
cd "$(dirname "$0")/.."
C=corpora
mkdir -p "$C/cache"

# Shallow, sparse clone of the folders we read from a GitHub repository.
sparse() {  # repo dir path...
  local repo=$1 dir=$2; shift 2
  if [ ! -d "$C/$dir/.git" ]; then
    echo "clone $repo"
    git clone -q --depth 1 --filter=blob:none --no-checkout "https://github.com/$repo" "$C/$dir"
  fi
  git -C "$C/$dir" sparse-checkout set --no-cone "$@"
  git -C "$C/$dir" checkout -q
}

# Latter-day Saint scriptures (Book of Mormon, Doctrine and Covenants, Pearl of Great Price)
sparse bcbooks/scriptures-json lds '/book-of-mormon.json' '/doctrine-and-covenants.json' '/pearl-of-great-price.json'

# Pali Canon and Chinese Agamas with English (SuttaCentral, CC0)
sparse suttacentral/bilara-data bilara '/root/pli/ms/' '/root/lzh/' '/html/pli/ms/' \
  '/translation/en/sujato/' '/translation/en/brahmali/'

# Rigveda (VedaWeb TEI: Devanagari, Latin, Griffith and others)
sparse VedaWebProject/vedaweb-data vedaweb '/rigveda/TEI/'

# Gita, Ramayana, Mahabharata, the other Vedas, Ramcharitmanas (DharmicData, ODbL)
sparse bhavykhatri/DharmicData dharmic '/SrimadBhagvadGita/' '/ValmikiRamayana/' '/AtharvaVeda/' \
  '/Samaveda/' '/Yajurveda/' '/Ramcharitmanas/' '/Mahabharata/Critical Edition/*.json'

# Sikh scriptures (Shabad OS database: Gurmukhi with English translations)
sparse shabados/shabados shabados '/database/collections/'

# Chinese classics (chinese-poetry: Four Books, Book of Odes) and the Daodejing
sparse chinese-poetry/chinese-poetry chinese '/四书五经/' '/论语/' '/诗经/'
sparse openbilly/daodejing_json daodejing '/*.json'

find "$C" -maxdepth 1
echo "corpora ready"
