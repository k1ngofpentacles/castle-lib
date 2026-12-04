"""Castle Lib animation settings: the lang entries NeoForge's ConfigurationScreen reads (animation batch 1 needs, item 6).

ConfigurationScreen shows a config key's name from `castlelib.configuration.<key>` and its tooltip from
`castlelib.configuration.<key>.tooltip` (the section the same, under its own key; the builder sets no translation key). The keys and the
tooltip texts (= the config comments) are read from rig/anim/AnimSwitches.java, the one place both the config spec and this file take
them from. Merges into en_us.json. Run from the module root: python -I tools/gen_anim_lang.py (gen_electrum.py runs it too, after it
rewrites en_us.json whole). Never hand-edit the JSON.
"""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
SRC = os.path.normpath(os.path.join(HERE, "..", "src", "main", "java", "dev", "movingcastle", "castlelib", "rig", "anim", "AnimSwitches.java"))
LANG = os.path.join(RES, "assets", "castlelib", "lang", "en_us.json")

# the switches' display names (the comments are the tooltips)
NAMES = {
    "enabled": "Animation clips",
    "locomotion": "Locomotion clips",
    "travel": "Travel clips",
    "hands": "Hand clips",
    "combat": "Combat clips",
    "casts": "Cast clips",
    "view_cue": "First-person eye motion",
}
SECTION_NAME = "Animation"
SECTION_TOOLTIP = "Castle Lib's animation clips: which groups play, and the small first-person eye motion."


def java_strings(block):
    return [m.replace('\\"', '"') for m in re.findall(r'"((?:[^"\\]|\\.)*)"', block)]


text = open(SRC, encoding="utf-8").read()
keys = java_strings(re.search(r"String\[\] KEYS = \{(.*?)\};", text, re.S).group(1))
comments = java_strings(re.search(r"String\[\] COMMENTS = \{(.*?)\};", text, re.S).group(1))
section = java_strings(re.search(r'String SECTION = (".*?");', text).group(1))[0]
assert len(keys) == len(comments) == len(NAMES) and set(keys) == set(NAMES), (keys, comments)

update = {
    "castlelib.configuration." + section: SECTION_NAME,
    "castlelib.configuration." + section + ".tooltip": SECTION_TOOLTIP,
}
for k, c in zip(keys, comments):
    update["castlelib.configuration." + k] = NAMES[k]
    update["castlelib.configuration." + k + ".tooltip"] = c

# lq-379: the enum option own_body_view (key, name, comment) sits beside the bit-set keys in AnimSwitches
own_key = java_strings(re.search(r'String OWN_BODY_VIEW_KEY = (".*?");', text).group(1))[0]
own_name = java_strings(re.search(r'String OWN_BODY_VIEW_NAME = (".*?");', text).group(1))[0]
own_comment = "".join(java_strings(re.search(r"String OWN_BODY_VIEW_COMMENT = (.*?);\n", text, re.S).group(1)))
update["castlelib.configuration." + own_key] = own_name
update["castlelib.configuration." + own_key + ".tooltip"] = own_comment

with open(LANG, encoding="utf-8") as f:
    data = json.load(f)
data.update(update)
with open(LANG, "w", newline="\n", encoding="utf-8") as f:
    json.dump(data, f, indent=2, ensure_ascii=False)
    f.write("\n")
print("anim lang: %d entries" % len(update))
