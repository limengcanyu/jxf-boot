#!/usr/bin/env bash
# 体检：scripts/ 下的 shell 脚本自身能不能活下来跑完。
#
# 起因（4.6.235）：release-check.sh 里写了 `echo "口径：$COV_SCOPE（..."`。
# 在 set -u 下，bash 的变量名只认 ASCII 字母数字下划线，但遇到多字节字符时有的版本
# 会把后面的全角字符一起当成变量名的一部分，于是去找一个叫 `COV_SCOPE（` 的变量，
# 直接 `unbound variable` 把脚本打死。而它死在 step 3 开头：step 4 的体检、step 5 的
# 清容器都没跑，退出码却还是 0——一个发版关卡脚本，静默地什么都没检查就说"通过"。
#
# 这类问题的共同点：**脚本自己坏了，但坏得像成功了**。所以单独做一项体检，
# 只查两件不会误报的事：
#   1. `bash -n` 语法能否通过；
#   2. 是否存在 `$VAR` 紧贴非 ASCII 字符（注释行不算，注释不执行）。
#
# 用法：./scripts/check-script-safety.sh [--strict]
#   --strict：发现问题返回 1（体检调用时用）；不加时只报告，返回 0。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

STRICT=0
for arg in "$@"; do
  case "$arg" in
    --strict) STRICT=1 ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "未知参数：$arg" >&2; exit 2 ;;
  esac
done

FILES=()
for f in scripts/*.sh; do
  [[ -f "$f" ]] && FILES+=("$f")
done

if [[ ${#FILES[@]} -eq 0 ]]; then
  echo "✗ scripts/ 下没有找到 shell 脚本" >&2
  exit 2
fi

PROBLEMS=0

echo "检查 ${#FILES[@]} 个脚本：语法 + 裸变量紧贴非 ASCII"

# 1) 语法
for f in "${FILES[@]}"; do
  if ! ERR="$(bash -n "$f" 2>&1)"; then
    echo "  ✗ 语法错误  $f"
    echo "$ERR" | sed 's/^/      /'
    PROBLEMS=$((PROBLEMS + 1))
  fi
done

# 2) $VAR 紧贴非 ASCII（含中文/全角括号/全角冒号等）
VAR_SCAN="$(python3 - "${FILES[@]}" <<'PY'
import re
import sys

# $name 后面紧跟非 ASCII 字符：bash 可能把它吃进变量名
pattern = re.compile(r'\$[A-Za-z_][A-Za-z0-9_]*[^\x00-\x7f]')
for path in sys.argv[1:]:
    with open(path, encoding='utf-8', errors='ignore') as f:
        for no, line in enumerate(f, 1):
            stripped = line.lstrip()
            if stripped.startswith('#'):
                continue          # 注释不执行，不算问题
            for m in pattern.finditer(line):
                frag = m.group(0)
                print(f'{path}:{no}: {frag}  → 改成 ${{{frag[1:-1]}}}')
PY
)"

if [[ -n "$VAR_SCAN" ]]; then
  echo
  echo "  裸变量紧贴非 ASCII（set -u 下会被当成变量名的一部分，unbound variable）："
  echo "$VAR_SCAN" | sed 's/^/      /'
  COUNT="$(echo "$VAR_SCAN" | wc -l | tr -d ' ')"
  PROBLEMS=$((PROBLEMS + COUNT))
fi

echo
if [[ $PROBLEMS -eq 0 ]]; then
  echo "✓ ${#FILES[@]} 个脚本：语法全部通过，无裸变量紧贴非 ASCII"
  exit 0
fi

echo "✗ 发现 $PROBLEMS 处问题" >&2
[[ $STRICT -eq 1 ]] && exit 1
exit 0