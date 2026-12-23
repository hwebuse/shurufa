#!/usr/bin/env bash
# ============================================================
# Shurufa 阶段 0 一键初始化脚本 (macOS / Linux / Git Bash)
#   1. 在仓库目录外部生成 ../shurufa_private_keys/release.jks (有效期 25 年)
#   2. 生成独立随机密码备忘文件 (chmod 600，不向终端打印明文密码)
#   3. 通过 gh secret set 静默写入 4 个 GitHub Actions Secrets
#   4. 如不存在，创建私有数据同步仓 hwebuse/shurufa_data
# ============================================================
set -euo pipefail

CODE_REPO="${CODE_REPO:-hwebuse/shurufa}"
DATA_REPO="${DATA_REPO:-hwebuse/shurufa_data}"
KEY_ALIAS="${KEY_ALIAS:-shurufa}"
VALIDITY_DAYS="${VALIDITY_DAYS:-9131}"
KEY_SIZE="${KEY_SIZE:-4096}"
DNAME="${DNAME:-CN=Shurufa, OU=OpenSource, O=hwebuse, L=CN, S=CN, C=CN}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
PARENT_DIR="$(cd "$REPO_ROOT/.." && pwd)"
KEY_DIR="$PARENT_DIR/shurufa_private_keys"
JKS_PATH="$KEY_DIR/release.jks"
MEMO_PATH="$KEY_DIR/keystore_backup.txt"

# 安全检查：密钥目录不得在源码仓库内部
case "$KEY_DIR" in
  "$REPO_ROOT"|"$REPO_ROOT"/*)
    echo "[错误] 密钥目录 $KEY_DIR 位于源码仓库内部，已中止。" >&2
    exit 1
    ;;
esac

# 检查依赖工具
for tool in keytool gh openssl base64; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "[缺少依赖] 未找到 $tool，请先安装后重试。" >&2
    echo "  macOS: brew install openjdk@17 gh" >&2
    echo "  Ubuntu/Debian: sudo apt install openjdk-17-jdk gh openssl" >&2
    exit 1
  fi
done

if ! gh auth status >/dev/null 2>&1; then
  echo "[未登录] 请先运行 gh auth login 完成授权后再执行本脚本。" >&2
  exit 1
fi

mkdir -p "$KEY_DIR"
chmod 700 "$KEY_DIR"

if [[ -f "$JKS_PATH" ]]; then
  echo "[中止] 已存在签名文件: $JKS_PATH (拒绝覆盖以防破坏后续 APK 升级)" >&2
  exit 1
fi

# 生成 32 位随机强密码（不打印到终端）
# PKCS12 规范下 storepass 与 keypass 保持一致
STORE_PASSWORD="$(openssl rand -base64 36 | tr -d '\r\n/+=' | cut -c1-32)"
KEY_PASSWORD="$STORE_PASSWORD"

echo "[执行] 正在生成 25 年有效期签名证书 (${KEY_SIZE}-bit RSA, PKCS12)..."
SHURUFA_STORE_PASS="$STORE_PASSWORD" SHURUFA_KEY_PASS="$KEY_PASSWORD" \
  keytool -genkeypair \
    -storetype PKCS12 \
    -keystore "$JKS_PATH" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize "$KEY_SIZE" \
    -validity "$VALIDITY_DAYS" \
    -dname "$DNAME" \
    -storepass:env SHURUFA_STORE_PASS \
    -keypass:env SHURUFA_KEY_PASS >/dev/null 2>&1

chmod 600 "$JKS_PATH"

umask 077
cat > "$MEMO_PATH" <<EOF
# Shurufa Android Release Keystore Backup
# 警告: 严禁将此文件或 release.jks 提交到任何公有仓库，请离线妥善备份！
CreatedAt=$(date -Iseconds)
KeystoreFile=$JKS_PATH
StoreType=PKCS12
ValidityDays=$VALIDITY_DAYS
KEY_ALIAS=$KEY_ALIAS
KEYSTORE_PASSWORD=$STORE_PASSWORD
KEY_PASSWORD=$KEY_PASSWORD
EOF
chmod 600 "$MEMO_PATH"

echo "[OK] 签名文件已生成: $JKS_PATH"
echo "[OK] 密码备忘已写入: $MEMO_PATH (未在终端打印明文)"

if ! gh repo view "$CODE_REPO" >/dev/null 2>&1; then
  echo "[提示] 未找到代码仓库 $CODE_REPO，请确认仓库已创建且当前账号有写权限。" >&2
  exit 1
fi

# 兼容 GNU base64 与 macOS base64，去除所有换行
KEYSTORE_B64="$(base64 < "$JKS_PATH" | tr -d '\r\n')"

printf '%s' "$KEYSTORE_B64" | gh secret set KEYSTORE_BASE64 --repo "$CODE_REPO"
echo "[OK] 已静默写入 Secret: KEYSTORE_BASE64 -> $CODE_REPO"
printf '%s' "$STORE_PASSWORD" | gh secret set KEYSTORE_PASSWORD --repo "$CODE_REPO"
echo "[OK] 已静默写入 Secret: KEYSTORE_PASSWORD -> $CODE_REPO"
printf '%s' "$KEY_ALIAS" | gh secret set KEY_ALIAS --repo "$CODE_REPO"
echo "[OK] 已静默写入 Secret: KEY_ALIAS -> $CODE_REPO"
printf '%s' "$KEY_PASSWORD" | gh secret set KEY_PASSWORD --repo "$CODE_REPO"
echo "[OK] 已静默写入 Secret: KEY_PASSWORD -> $CODE_REPO"

unset KEYSTORE_B64 STORE_PASSWORD KEY_PASSWORD

if gh repo view "$DATA_REPO" >/dev/null 2>&1; then
  echo "[OK] 私有同步仓已存在: $DATA_REPO (跳过创建)"
else
  echo "[执行] 正在创建私有同步仓: $DATA_REPO ..."
  gh repo create "$DATA_REPO" --private --add-readme
  echo "[OK] 已创建私有同步仓: $DATA_REPO"
fi

echo ""
echo "===== 阶段 0 密钥与仓库初始化完成 ====="
echo "1. 请立即将 $KEY_DIR 离线备份到安全位置。"
echo "2. 已在 $CODE_REPO 配置 4 个 Secrets。"
echo "3. 私有同步仓就绪: https://github.com/$DATA_REPO"
