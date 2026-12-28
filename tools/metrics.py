#!/usr/bin/env python3
"""拾念代码体检测量：规模 / 大文件 / 包依赖 / 循环依赖 / fan-in-out / 公共 API / 提交改动面。

用法（在仓库任意位置）：
  python3 tools/metrics.py [--root /workspace/Shinian] [--commits 20]
"""
import argparse
import os
import re
import subprocess
from collections import Counter, defaultdict

PACKAGE_RE = re.compile(r'^\s*package\s+([A-Za-z0-9_.]+)')
IMPORT_RE = re.compile(r'^\s*import\s+(?:static\s+)?([A-Za-z0-9_.]+)')
DECL_RE = re.compile(
    r'^(?:(?:public|open|abstract|data|sealed|enum|annotation|inner|value|inline|suspend|operator|infix|tailrec|external|override|lateinit|const|companion|expect|actual)\s+)*'
    r'(class|interface|object|fun|val|var|typealias)\b'
)
VIS_RE = re.compile(r'\b(private|internal|protected)\b')


def clean_lines(path):
    try:
        return open(path, 'r', encoding='utf-8', errors='ignore').read().splitlines()
    except OSError:
        return []


def count_public_api(lines):
    """近似统计 Kotlin 顶层 public 声明数（忽略注释/字符串里的花括号误差）。"""
    depth = 0
    api = 0
    in_block = False
    for raw in lines:
        line = raw.strip()
        if in_block:
            if '*/' in line:
                in_block = False
                line = line.split('*/', 1)[1].strip()
            else:
                continue
        if '/*' in line:
            before, _, after = line.partition('/*')
            if '*/' in after:
                line = (before + ' ' + after.split('*/', 1)[1]).strip()
            else:
                in_block = True
                line = before.strip()
        if '//' in line:
            line = line.split('//', 1)[0].strip()
        if not line:
            continue
        if depth == 0 and DECL_RE.match(line) and not VIS_RE.search(line):
            api += 1
        # 粗略维护花括号深度（不处理双引号模板，用于排序足够）
        depth += line.count('{') - line.count('}')
        if depth < 0:
            depth = 0
    return api


def collect(root):
    main_dir = os.path.join(root, 'app', 'src', 'main', 'java')
    test_dir = os.path.join(root, 'app', 'src', 'test')
    res_dir = os.path.join(root, 'app', 'src', 'main', 'res')
    docs_dir = os.path.join(root, 'docs')

    files = []  # (path, kind, lines)
    kt_main = []
    for base in (main_dir, test_dir):
        if not os.path.isdir(base):
            continue
        for dirpath, _, names in os.walk(base):
            for n in names:
                if n.endswith('.kt'):
                    p = os.path.join(dirpath, n)
                    lines = clean_lines(p)
                    kind = 'main' if base == main_dir else 'test'
                    files.append((p, kind, len(lines)))
                    if kind == 'main':
                        kt_main.append((p, lines))

    xml_files = []
    if os.path.isdir(res_dir):
        for dirpath, _, names in os.walk(res_dir):
            for n in names:
                if n.endswith('.xml'):
                    p = os.path.join(dirpath, n)
                    lines = len(clean_lines(p))
                    xml_files.append((p, lines))

    docs_lines = 0
    if os.path.isdir(docs_dir):
        for dirpath, _, names in os.walk(docs_dir):
            for n in names:
                if n.endswith('.md'):
                    docs_lines += len(clean_lines(os.path.join(dirpath, n)))

    return files, kt_main, xml_files, docs_lines


def package_analysis(kt_main):
    pkgs = set()
    file_pkg = {}
    file_lines = {}
    file_api = {}
    file_imports = {}
    for p, lines in kt_main:
        pkg = ''
        for ln in lines:
            m = PACKAGE_RE.match(ln)
            if m:
                pkg = m.group(1)
                break
        if not pkg:
            pkg = '(root)'
        pkgs.add(pkg)
        file_pkg[p] = pkg
        file_lines[p] = len(lines)
        file_api[p] = count_public_api(lines)
        imports = []
        for ln in lines:
            m = IMPORT_RE.match(ln)
            if m:
                imports.append(m.group(1))
        file_imports[p] = imports

    # 把 import 映射到项目内最长匹配的包前缀
    sorted_pkgs = sorted((p for p in pkgs if p != '(root)'), key=len, reverse=True)
    pkg_edges = defaultdict(Counter)  # src -> dst -> import count
    for p, imps in file_imports.items():
        src = file_pkg[p]
        for imp in imps:
            target = None
            if imp in pkgs:
                target = imp
            else:
                for cand in sorted_pkgs:
                    if imp.startswith(cand + '.'):
                        target = cand
                        break
            if target and target != src:
                pkg_edges[src][target] += 1

    pkg_files = Counter(file_pkg.values())
    pkg_lines = Counter()
    pkg_api = Counter()
    for p in file_pkg:
        pkg_lines[file_pkg[p]] += file_lines[p]
        pkg_api[file_pkg[p]] += file_api[p]

    fan_out = {p: len(pkg_edges.get(p, {})) for p in pkgs}
    fan_in = Counter()
    for src, dsts in pkg_edges.items():
        for dst in dsts:
            fan_in[dst] += 1

    # Tarjan SCC on package graph
    index = 0
    stack = []
    on_stack = set()
    indices = {}
    low = {}
    sccs = []

    def strongconnect(v):
        nonlocal index
        indices[v] = low[v] = index
        index += 1
        stack.append(v)
        on_stack.add(v)
        for w in pkg_edges.get(v, {}):
            if w not in indices:
                strongconnect(w)
                low[v] = min(low[v], low[w])
            elif w in on_stack:
                low[v] = min(low[v], indices[w])
        if low[v] == indices[v]:
            comp = []
            while True:
                w = stack.pop()
                on_stack.remove(w)
                comp.append(w)
                if w == v:
                    break
            if len(comp) > 1:
                sccs.append(sorted(comp))

    for p in sorted(pkgs):
        if p not in indices:
            strongconnect(p)

    return {
        'pkgs': pkgs,
        'file_pkg': file_pkg,
        'file_lines': file_lines,
        'file_api': file_api,
        'pkg_files': pkg_files,
        'pkg_lines': pkg_lines,
        'pkg_api': pkg_api,
        'pkg_edges': pkg_edges,
        'fan_out': fan_out,
        'fan_in': fan_in,
        'cycles': sccs,
    }


def git_stats(root, n_commits):
    def run(args):
        try:
            r = subprocess.run(['git', '-C', root] + args, capture_output=True, text=True, timeout=20)
            return r.stdout if r.returncode == 0 else ''
        except Exception:
            return ''

    out = run(['log', f'-{n_commits}', '--pretty=format:@@%h|%ad|%s', '--date=short', '--name-only'])
    commits = []
    cur = None
    if out:
        for line in out.splitlines():
            if line.startswith('@@'):
                if cur:
                    commits.append(cur)
                parts = line[2:].split('|', 2)
                cur = {'hash': parts[0], 'date': parts[1] if len(parts) > 1 else '',
                       'subject': parts[2] if len(parts) > 2 else '', 'files': []}
            elif line.strip() and cur is not None:
                cur['files'].append(line.strip())
        if cur:
            commits.append(cur)
    counts = [len(c['files']) for c in commits]
    dirty = [l.strip() for l in run(['status', '--short']).splitlines() if l.strip()]
    return commits, counts, dirty


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--root', default=os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))
    ap.add_argument('--commits', type=int, default=20)
    args = ap.parse_args()
    root = args.root

    files, kt_main, xml_files, docs_lines = collect(root)
    main_kt = [f for f in files if f[1] == 'main']
    test_kt = [f for f in files if f[1] == 'test']
    main_lines = sum(f[2] for f in main_kt)
    test_lines = sum(f[2] for f in test_kt)
    xml_lines = sum(l for _, l in xml_files)

    print('# 拾念 · 代码体检测量')
    print()
    print('## 1. 规模')
    print('| 范围 | 文件数 | 行数 |')
    print('|---|---:|---:|')
    print(f'| 主 Kotlin (app/src/main/java) | {len(main_kt)} | {main_lines} |')
    print(f'| 测试 Kotlin (app/src/test) | {len(test_kt)} | {test_lines} |')
    print(f'| res XML | {len(xml_files)} | {xml_lines} |')
    print(f'| docs Markdown | - | {docs_lines} |')
    print(f'| 运行时代码 (主 Kotlin + XML) | - | {main_lines + xml_lines} |')
    print(f'| 含测试合计 (主 Kotlin + 测试 + XML) | - | {main_lines + test_lines + xml_lines} |')
    print()

    print('## 2. 最大文件 Top 15')
    print('| 行数 | 文件 |')
    print('|---:|---|')
    all_files = [(p, kind, lines) for p, kind, lines in files]
    for p, kind, lines in sorted(all_files, key=lambda x: x[2], reverse=True)[:15]:
        rel = os.path.relpath(p, root)
        print(f'| {lines} | `{rel}` |')
    print()

    pa = package_analysis(kt_main)
    print('## 3. 包规模 / 依赖概览')
    print(f'项目内 Kotlin 包数：{len(pa["pkgs"])}')
    print()
    print('### 最大包（按行数）')
    print('| 行数 | 文件 | 公共API≈ | fan-in | fan-out | 包 |')
    print('|---:|---:|---:|---:|---:|---|')
    for pkg, lines in pa['pkg_lines'].most_common(12):
        print(f'| {lines} | {pa["pkg_files"][pkg]} | {pa["pkg_api"][pkg]} | '
              f'{pa["fan_in"].get(pkg, 0)} | {pa["fan_out"].get(pkg, 0)} | `{pkg}` |')
    print()
    print('### fan-out 最大（依赖别人最多）')
    for pkg in sorted(pa['fan_out'], key=lambda p: (-pa['fan_out'][p], p))[:10]:
        print(f'- `{pkg}` ← out={pa["fan_out"][pkg]} in={pa["fan_in"].get(pkg, 0)} '
              f'files={pa["pkg_files"].get(pkg, 0)} lines={pa["pkg_lines"].get(pkg, 0)}')
    print()
    print('### fan-in 最大（被依赖最多）')
    for pkg in sorted(pa['fan_in'], key=lambda p: (-pa['fan_in'][p], p))[:10]:
        print(f'- `{pkg}` ← in={pa["fan_in"][pkg]} out={pa["fan_out"].get(pkg, 0)} '
              f'files={pa["pkg_files"].get(pkg, 0)} lines={pa["pkg_lines"].get(pkg, 0)}')
    print()
    print('### 包级循环依赖')
    if pa['cycles']:
        for comp in pa['cycles']:
            print('- ' + ' ↔ '.join(f'`{c}`' for c in comp))
    else:
        print('- 未发现包级循环依赖')
    print()

    print('## 4. 最近提交改动面')
    commits, counts, dirty = git_stats(root, args.commits)
    if counts:
        print(f'最近 {len(counts)} 次提交：平均改 {sum(counts)/len(counts):.1f} 个文件，'
              f'最少 {min(counts)}，最多 {max(counts)}')
        print()
        print('| 文件数 | 提交 |')
        print('|---:|---|')
        for c in sorted(commits, key=lambda c: len(c['files']), reverse=True)[:8]:
            print(f'| {len(c["files"])} | `{c["hash"]}` {c["date"]} {c["subject"][:50]} |')
    else:
        print('- 非 git 仓库或没有提交记录')
    print()
    print(f'当前工作区未提交改动文件：{len(dirty)}')
    for l in dirty[:10]:
        print(f'- `{l}`')


if __name__ == '__main__':
    main()
