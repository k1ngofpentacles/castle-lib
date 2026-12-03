"""Generates assets/castlelib/pose_bands/<name>.json (rig P4c): the body-state band pose offsets.

Run from the module root: python -I tools/gen_pose_bands.py
Starting values = docs/design/castle-lib-physiology.md section 6.2. Conventions (joints.json, anatomical): arm_flexion
positive raises the arm forward (a droop is negative); arm_abduction positive is away from the body; head_flexion positive
nods down; item_pitch positive is tip down; bob_shoulder_px is the shoulder elevation amplitude in px.
Every value is PROVISIONAL(physiology-band-pose); a number the spec gives is marked in the note, a number it does not is a GUESS.
"""
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "castlelib", "pose_bands")
TAG = "PROVISIONAL(physiology-band-pose): "

FILES = {
    "worn": ("spec 6.2: idle weapon arm droops 8, elbow +10, slower idle bob; bob numbers GUESS", {
        "main_arm_flexion": -8, "elbow_flexion": 10, "bob_hz": 0.2, "bob_waist_deg": 0.6, "bob_shoulder_px": 0.15}),
    "spent": ("spec 6.2: both arms droop 18, weapon tip down 12, elbow +20, bob 0.4 Hz, head down 5; bob amplitudes GUESS", {
        "main_arm_flexion": -18, "off_arm_flexion": -18, "item_pitch": 12, "elbow_flexion": 20, "head_flexion": 5,
        "bob_hz": 0.4, "bob_waist_deg": 1.5, "bob_shoulder_px": 0.4}),
    "surge": ("spec 6.2: guard up, weapon arm pitch -10 (spec sign: xRot, so raised = +10 flexion here), off arm in, "
              "elbow +25, bob 0.8 Hz; the off arm 8 degrees in and the amplitudes are GUESS", {
        "main_arm_flexion": 10, "off_arm_abduction": -8, "elbow_flexion": 25, "bob_hz": 0.8, "bob_waist_deg": 1.2,
        "bob_shoulder_px": 0.3}),
    "crash": ("spec 6.2: both arms droop 22, elbow +20, head down 8; the tremor itself is tremor.json (the TREMOR flag)", {
        "main_arm_flexion": -22, "off_arm_flexion": -22, "elbow_flexion": 20, "head_flexion": 8}),
    "cold": ("flag COLD, spec 6.2: arms in 6, shiver 1 at 10 Hz, elbow +15", {
        "main_arm_abduction": -6, "off_arm_abduction": -6, "elbow_flexion": 15, "tremor_hz": 10, "tremor_deg": 1}),
    "hot": ("flag HOT, spec 6.2: breathing bob +0.1 Hz (modelled as its own faint wave at 0.1 Hz; amplitudes GUESS)", {
        "bob_hz": 0.1, "bob_waist_deg": 0.4, "bob_shoulder_px": 0.1}),
    "tremor": ("flag TREMOR (the crash tremor running, BodyBand.TREMOR), spec 6.2: 1-2 degrees at 8-10 Hz on the forearm; 1.5 at 9", {
        "tremor_hz": 9, "tremor_deg": 1.5}),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, (note, values) in FILES.items():
        doc = {"_note": TAG + note}
        doc.update(values)
        with open(os.path.join(OUT, name + ".json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(doc, f, indent=2)
            f.write("\n")
    print("pose_bands: wrote %d files" % len(FILES))


if __name__ == "__main__":
    main()
