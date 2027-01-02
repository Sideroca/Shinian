#!/usr/bin/env python3
"""轻量本地代码地图（不调用任何模型 API）：
- 解析主 Kotlin 源文件的包、顶层声明、import；
- 生成文件卡片、反向依赖和传递影响面；
- 用法：
    python3 tools/code_map.py                 # 全局热点
    python3 tools/code_map.py --file app/src/main/java/.../EditorSession.kt
    python3 tools/code_map.py --impact app/src/main/java/.../Article.kt
    python3 tools/code_map.py --json
"""
import argparse
import json
import os
import re
from collections import defaultdict, deque

PACKAGE_RE = re.compile(r'^\s*package\s+([A-Za-z0-9_.]+)')
IMPORT_RE = re.compile(r'^\s*import\s+(?:static\s+)?([A-Za-z0-9_.*]+)')
DECL_RE = re.compile(
    r'^(?:(?:public|internal|open|abstract|data|sealed|enum|annotation|inner|value|inline|suspend|operator|infix|tailrec|external|override|lateinit|const|companion|expect|actual)\s+)*'
    r'(class|interface|object|fun|val|var|typealias)\s+([A-Za-z_][A-Za-z0-9_]*)'
)
VIS_RE = re.compile(r'^\s*(private|protected)\b')


def strip_comments(lines):
    in_block = False
    out = []
    for raw in lines:
        line = raw
        if in_block:
            if '*/' in line:
                in_block = False
                line = line.split('*/', 1)[1]
            else:
                continue
        while '/*' in line:
            before, _, after = line.partition('/*')
            if '*/' in after:
                line = before + after.split('*/', 1)[1]
            else:
                in_block = True
                line = before
                break
        if '//' in line:
            line = line.split('//', 1)[0]
        out.append(line)
    return out


def parse_file(path):
    try:
        with open(path, 'r', encoding='utf-8', errors='ignore') as fh:
            lines = fh.read().splitlines()
    except OSError:
        lines = []
    cleaned = strip_comments(lines)
    pkg = ''
    imports = []
    symbols = []
    depth = 0
    for line in cleaned:
        if not pkg:
            m = PACKAGE_RE.match(line)
            if m:
                pkg = m.group(1)
        m = IMPORT_RE.match(line)
        if m:
            imports.append(m.group(1))
            continue
        s = line.strip()
        if depth == 0 and s and not VIS_RE.match(line):
            m = DECL_RE.match(s)
            if m:
                symbols.append((m.group(1), m.group(2)))
        # 粗略花括号深度（字符串内花括号极少，局部误差可接受）
        depth = max(0, depth + line.count('{') - line.count('}'))
    return {'path': path, 'package': pkg or '(root)', 'lines': len(lines),
            'imports': imports, 'symbols': symbols}


def iter_kotlin_files(root, include_tests=False):
    """按稳定顺序列出仓库里的 Kotlin 源文件（main；可选 test）。"""
    bases = [os.path.join(root, 'app', 'src', 'main', 'java')]
    if include_tests:
        bases.append(os.path.join(root, 'app', 'src', 'test', 'java'))
    out = []
    for src in bases:
        if not os.path.isdir(src):
            continue
        for dp, _, names in os.walk(src):
            for n in sorted(names):
                if n.endswith('.kt'):
                    out.append(os.path.join(dp, n))
    return out


def build(root, include_tests=False):
    files = [parse_file(p) for p in iter_kotlin_files(root, include_tests=include_tests)]
    by_path = {os.path.relpath(f['path'], root): f for f in files}
    pkg_files = defaultdict(list)
    sym_to_file = {}
    for rel, f in by_path.items():
        pkg_files[f['package']].append(rel)
        for kind, name in f['symbols']:
            sym_to_file.setdefault(f"{f['package']}.{name}", rel)
    deps = {rel: set() for rel in by_path}
    rev = {rel: set() for rel in by_path}
    for rel, f in by_path.items():
        for imp in f['imports']:
            targets = []
            if imp.endswith('.*'):
                targets = pkg_files.get(imp[:-2], [])
            else:
                if imp in sym_to_file:
                    targets = [sym_to_file[imp]]
                else:
                    # 可能是嵌套类/函数，向最长包前缀退化
                    parts = imp.split('.')
                    for i in range(len(parts) - 1, 0, -1):
                        fq = '.'.join(parts[:i])
                        if fq in sym_to_file:
                            targets = [sym_to_file[fq]]
                            break
                    # 非通配符 import 找不到符号就忽略（如生成的 R），不能把整个包当依赖
            for t in targets:
                if t != rel:
                    deps[rel].add(t)
                    rev[t].add(rel)
    # 传递影响面（反向 BFS）
    impact_count = {}
    for rel in by_path:
        seen = set()
        q = deque(rev[rel])
        while q:
            x = q.popleft()
            if x in seen:
                continue
            seen.add(x)
            q.extend(rev[x] - seen)
        impact_count[rel] = len(seen)
    return by_path, deps, rev, impact_count


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--root', default=os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))
    ap.add_argument('--file')
    ap.add_argument('--impact')
    ap.add_argument('--json', action='store_true')
    ap.add_argument('--tests', action='store_true', help='同时扫描 app/src/test（默认只 main，保持旧行为）')
    args = ap.parse_args()
    root = args.root
    by_path, deps, rev, impact_count = build(root, include_tests=args.tests)

    def find(rel):
        rel = os.path.relpath(os.path.abspath(rel), root) if os.path.isabs(rel) else rel
        if rel in by_path:
            return rel
        # 支持只给文件名
        hits = [p for p in by_path if p.endswith('/' + rel) or os.path.basename(p) == rel]
        return hits[0] if len(hits) == 1 else None

    if args.json:
        data = {}
        for rel, f in by_path.items():
            data[rel] = {
                'package': f['package'], 'lines': f['lines'],
                'symbols': [{'kind': k, 'name': n} for k, n in f['symbols']],
                'dependencies': sorted(deps[rel]),
                'dependents': sorted(rev[rel]),
                'transitive_impact': impact_count[rel],
            }
        print(json.dumps(data, ensure_ascii=False, indent=2))
        return

    if args.file or args.impact:
        rel = find(args.file or args.impact)
        if not rel:
            print('找不到文件，请给仓库相对路径或唯一文件名')
            return
        f = by_path[rel]
        if args.file:
            print(f"# {rel}")
            print(f"- 包：`{f['package']}`")
            print(f"- 行数：{f['lines']}")
            print(f"- 公共/顶层符号：{len(f['symbols'])}")
            for k, n in f['symbols'][:30]:
                print(f"  - {k} `{n}`")
            if len(f['symbols']) > 30:
                print(f"  - …其余 {len(f['symbols']) - 30} 个")
            print(f"- 直接依赖（{len(deps[rel])}）：")
            for p in sorted(deps[rel])[:20]:
                print(f"  - `{p}`")
            print(f"- 被依赖（{len(rev[rel])}，传递影响 {impact_count[rel]} 个文件）：")
            for p in sorted(rev[rel])[:20]:
                print(f"  - `{p}`")
        if args.impact:
            seen = set()
            q = deque(rev[rel])
            levels = []
            while q:
                layer = list(q)
                q.clear()
                nxt = []
                for x in layer:
                    if x in seen:
                        continue
                    seen.add(x)
                    nxt.append(x)
                if nxt:
                    levels.append(nxt)
                    for x in nxt:
                        q.extend(rev[x] - seen)
            print(f"# 修改 `{rel}` 的传递影响面：{len(seen)} 个文件")
            for i, layer in enumerate(levels, 1):
                print(f"- 第 {i} 层（{len(layer)}）：")
                for p in sorted(layer)[:25]:
                    print(f"  - `{p}`")
                if len(layer) > 25:
                    print(f"  - …其余 {len(layer) - 25} 个")
        return

    print('# 代码地图摘要\n')
    print(f'主 Kotlin 文件数：{len(by_path)}')
    print(f'文件间内部依赖边数：{sum(len(v) for v in deps.values())}')
    print('\n## 被依赖最多 / 影响面最大 Top 15')
    print('| 被直接依赖 | 传递影响文件数 | 文件 |')
    print('|---:|---:|---|')
    for rel in sorted(by_path, key=lambda p: (-len(rev[p]), -impact_count[p], p))[:15]:
        print(f'| {len(rev[rel])} | {impact_count[rel]} | `{rel}` |')
    print('\n## 直接依赖别人最多 Top 10')
    for rel in sorted(by_path, key=lambda p: (-len(deps[p]), p))[:10]:
        print(f'- `{rel}` → {len(deps[rel])} 个文件')
    print('\n用法：`--file <路径>` 看文件卡片，`--impact <路径>` 看影响面，`--json` 导出完整代码地图。')


if __name__ == '__main__':
    main()
