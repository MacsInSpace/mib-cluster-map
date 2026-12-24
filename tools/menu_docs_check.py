#!/usr/bin/env python3
"""The green menu, the settings page and the docs list the same things (CONTRIBUTING.md rule 20).

  python3 -I tools/menu_docs_check.py                    menu against docs/Settings.md
  python3 -I tools/menu_docs_check.py --page <file.msd>  also against mib-settings' page file

Menu: every setting scripts/menu_switch.sh accepts and every ClusterMap screen in
greenmenu/cluster-map.esd is on docs/Settings.md.
Page: every one of those settings is on the page, every menu script is on the page, switches a
setting that is, or is in GREEN_ONLY with a reason; every script the page runs exists; every
setting on the page is on docs/Settings.md and every group is on docs/SettingsPage.md.
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# Menu scripts that stay off the page, and why. A new menu script goes on the page or here.
GREEN_ONLY = {
    'install.sh': 'replaces the software the page runs in',
    'uninstall.sh': 'the same',
    'collect_for_porting_full.sh': 'takes longer than the page lets a script run',
    'opt_settings_on.sh': 'the page is not there yet',
    'switch_to_turn_by_turn.sh': 'replaces the map package',
    'full_frame_on.sh': 'on the page as CLUSTERMAP_PICTURE',
    'full_frame_off.sh': 'on the page as CLUSTERMAP_PICTURE',
    'full_frame_720p.sh': 'on the page as CLUSTERMAP_PICTURE',
    'full_frame_1080p.sh': 'on the page as CLUSTERMAP_PICTURE',
    'restart.sh': 'on the page as the installed soft_restart.sh',
}


def read(*p):
    with open(os.path.join(ROOT, *p), encoding='utf-8') as f:
        return f.read()


def documented(key, lines):
    """The full name, or the docs' short form: `NAME_A`, `_B` on one line for NAME_B."""
    for l in lines:
        if re.search(r'\b%s\b' % re.escape(key), l):
            return True
        names = re.findall(r'\b(?:CLUSTERMAP|GAL)_[A-Z0-9_]+\b', l)
        for short in re.findall(r'(?<=[>`])_[A-Z0-9_]+(?=[<`=])', l):
            if key.endswith(short):
                stem = key[:-len(short)]
                if any(n == stem or n.startswith(stem + '_') for n in names):
                    return True
    return False


def main():
    bad = []
    settings = read('docs', 'Settings.md')
    lines = settings.splitlines()
    keys = sorted(set(re.findall(r'\b((?:CLUSTERMAP|GAL)_[A-Z0-9_]+)=', read('scripts', 'menu_switch.sh'))))
    esd = read('greenmenu', 'cluster-map.esd')
    screens = re.findall(r'^\s*screen\s+(ClusterMap\w*)', esd, re.M)
    scripts = sorted(set(re.findall(r'ClusterMap/GEM/([A-Za-z0-9_]+\.sh)', esd)))
    if not keys or not screens or not scripts:
        bad.append('nothing found to check: did menu_switch.sh or cluster-map.esd change shape?')
    bad += ['%s is a menu switch but not on docs/Settings.md' % k for k in keys if not documented(k, lines)]
    bad += ['menu screen %s is not on docs/Settings.md' % s for s in screens if '`%s`' % s not in settings]

    if len(sys.argv) > 2 and sys.argv[1] == '--page':
        with open(sys.argv[2], encoding='utf-8') as f:
            msd = f.read()
        page = re.findall(r'^(?:switch|tristate|choice|slider)\s+(\w+)', msd, re.M)
        groups = re.findall(r'^group\s+"([^"]+)"', msd, re.M)
        runs = re.findall(r'"card:ClusterMap/GEM/([^"]+)"', msd)
        doc = read('docs', 'SettingsPage.md')
        bad += ['%s is a menu switch but not on the page' % k for k in keys if k not in page]
        bad += ['%s is on the page but not on docs/Settings.md' % k for k in page if not documented(k, lines)]
        bad += ['page group "%s" is not on docs/SettingsPage.md' % g for g in groups if g not in doc]
        for s in runs:
            if not os.path.isfile(os.path.join(ROOT, 'greenmenu', 'GEM', s)):
                bad.append('the page runs GEM/%s, which does not exist' % s)
        for s in scripts:
            if s in runs or s in GREEN_ONLY:
                continue
            body = read('greenmenu', 'GEM', s) if os.path.isfile(os.path.join(ROOT, 'greenmenu', 'GEM', s)) else ''
            if not any(re.search(r'\b%s\b' % k, body) for k in page):
                bad.append('menu script GEM/%s is neither on the page nor in GREEN_ONLY' % s)
    for b in bad:
        print('MENU_DOCS: ' + b)
    print('MENU_DOCS_OK' if not bad else 'MENU_DOCS_FAILED (%d)' % len(bad))
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main())
