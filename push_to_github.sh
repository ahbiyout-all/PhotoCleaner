#!/usr/bin/env bash
# Termux에서 실행: bash push_to_github.sh
# 토큰 없이 SSH 키로 GitHub에 푸시합니다.
set -euo pipefail

OWNER="ahbiyout-all"
REPO="PhotoCleaner"
BRANCH="main"
HTTPS_REMOTE="https://github.com/${OWNER}/${REPO}.git"
SSH_REMOTE="git@github.com:${OWNER}/${REPO}.git"

echo "== PhotoCleaner → GitHub (SSH, 토큰 없음) =="

command -v git >/dev/null 2>&1 || { echo "git 필요: pkg install git openssh"; exit 1; }
command -v ssh >/dev/null 2>&1 || { echo "ssh 필요: pkg install openssh"; exit 1; }

# 1) SSH 키 준비
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
KEY="$HOME/.ssh/id_ed25519"
if [ ! -f "$KEY" ]; then
  echo "[1/4] SSH 키 생성..."
  ssh-keygen -t ed25519 -C "termux-${REPO}" -f "$KEY" -N ""
else
  echo "[1/4] 기존 SSH 키 사용: $KEY"
fi

echo ""
echo "아래 공개키를 GitHub에 등록하세요 (한 번만 하면 됩니다):"
echo "  https://github.com/settings/ssh/new"
echo "  Title: termux-photocleaner / Key type: Authentication / Key: 아래 내용"
echo "------------------------------------------------------------"
cat "${KEY}.pub"
echo "------------------------------------------------------------"
if command -v termux-clipboard-set >/dev/null 2>&1; then
  termux-clipboard-set < "${KEY}.pub"
  echo "(공개키를 클립보드에 복사했습니다)"
fi
echo ""
read -rp "GitHub에 키를 추가했으면 Enter를 누르세요..."

# 2) 로컬 저장소 준비 (기존 ~/gh 우선)
DEST="$HOME/gh"
if [ -d "$DEST/.git" ]; then
  echo "[2/4] 기존 저장소 사용: $DEST"
else
  echo "[2/4] 저장소 clone..."
  rm -rf "$DEST"
  git clone "$HTTPS_REMOTE" "$DEST"
fi

# 3) 프로젝트 파일 동기화 (ZIP 또는 압축 해제된 폴더)
SRC=""
# 인자로 소스 폴더/ZIP 지정 가능
if [ "${1:-}" != "" ]; then
  if [ -d "$1" ]; then SRC="$1";
  elif [ -f "$1" ]; then ZIP_PATH="$1"; fi
fi

if [ -z "${SRC}" ]; then
  # 흔한 위치 자동 탐색
  for cand in \
    "$HOME/project/PhotoCleaner" \
    "$HOME/storage/downloads/PhotoCleaner/PhotoCleaner" \
    "$HOME/storage/downloads/PhotoCleaner" \
    "$HOME/PhotoCleaner"; do
    if [ -f "$cand/app/build.gradle" ]; then SRC="$cand"; break; fi
  done
fi

if [ -z "${SRC}" ] && [ -z "${ZIP_PATH:-}" ]; then
  ZIP_PATH=$(find "$HOME/storage/downloads" "$HOME" -maxdepth 4 -iname 'PhotoCleaner*.zip' 2>/dev/null | head -1 || true)
fi

if [ -n "${SRC}" ]; then
  echo "[3/4] 소스 복사: $SRC"
  cp -a "$SRC"/. "$DEST"/
elif [ -n "${ZIP_PATH:-}" ] && [ -f "${ZIP_PATH}" ]; then
  echo "[3/4] ZIP에서 복사: $ZIP_PATH"
  TMP_EXTRACT="$HOME/.photocleaner_extract"
  rm -rf "$TMP_EXTRACT"
  mkdir -p "$TMP_EXTRACT"
  unzip -q -o "$ZIP_PATH" -d "$TMP_EXTRACT"
  if [ -f "$TMP_EXTRACT/PhotoCleaner/app/build.gradle" ]; then
    cp -a "$TMP_EXTRACT/PhotoCleaner"/. "$DEST"/
  else
    cp -a "$TMP_EXTRACT"/. "$DEST"/
  fi
  rm -rf "$TMP_EXTRACT"
else
  echo "[3/4] 소스 파일을 찾지 못했습니다 (이미 ~/gh에 있으면 그대로 진행)."
fi

# 4) 커밋 & SSH 푸시
cd "$DEST"
git add -A
if git diff --cached --quiet; then
  echo "[4/4] 새로 커밋할 변경 없음."
else
  git -c user.name="PhotoCleaner" \
      -c user.email="photocleaner@users.noreply.github.com" \
      commit -m "Add full PhotoCleaner Android app"
fi

git remote set-url origin "$SSH_REMOTE"
export GIT_SSH_COMMAND="ssh -i $KEY -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new"
echo "[4/4] SSH로 push..."
git push -u origin "$BRANCH"

echo ""
echo "완료! Actions: https://github.com/${OWNER}/${REPO}/actions"
