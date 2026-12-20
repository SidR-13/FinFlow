#!/usr/bin/env python3
"""Runs scripts/demo-walkthrough.sh for real and renders what it printed as a GIF.

    python3 -I scripts/media/terminal-gif.py OUTPUT.gif

The script's output and the time each line arrived are captured through a pseudo-terminal (so the colours
are the real ones). The GIF replays them: the command is typed, each line appears when it appeared, and
the pauses are the script's own (WALKTHROUGH_PAUSE). Nothing is added to the output. Needs Pillow and the
demo from scripts/demo.sh running. Used instead of vhs or asciinema + agg, which were not installed.
"""
import os, pty, re, select, subprocess, sys, time
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
COLS, ROWS = 96, 36
FONT_PATH = "/System/Library/Fonts/Menlo.ttc"
FONT_SIZE = 15
PAD = 18
BG, FG, DIM, GREEN = (24, 26, 33), (222, 224, 230), (130, 136, 150), (110, 214, 140)
CMD = "scripts/demo-walkthrough.sh"


def capture():
    env = dict(os.environ, WALKTHROUGH_PAUSE="1.6", TERM="xterm-256color", COLUMNS=str(COLS))
    master, slave = pty.openpty()
    proc = subprocess.Popen(["bash", os.path.join(ROOT, CMD)], stdout=slave, stderr=slave, stdin=subprocess.DEVNULL, env=env, cwd=ROOT)
    os.close(slave)
    start, chunks = time.time(), []
    while True:
        r, _, _ = select.select([master], [], [], 0.1)
        if r:
            try:
                data = os.read(master, 4096)
            except OSError:
                break
            if not data:
                break
            chunks.append((time.time() - start, data.decode("utf-8", "replace")))
        elif proc.poll() is not None:
            break
    code = proc.wait()
    if code != 0:
        sys.exit(f"walkthrough exited with {code}")
    return chunks


def split_lines(chunks):
    """[(time, line)] with the ANSI codes still in the line."""
    out, buf = [], ""
    for ts, text in chunks:
        for ch in text.replace("\r\n", "\n"):
            if ch == "\n":
                out.append((ts, buf)); buf = ""
            else:
                buf += ch
    if buf:
        out.append((chunks[-1][0], buf))
    return out


ANSI = re.compile(r"\x1b\[([0-9;]*)m")


def spans(line):
    """[(text, colour, bold)] from a line with SGR codes."""
    colour, bold, pos, res = FG, False, 0, []
    for m in ANSI.finditer(line):
        if m.start() > pos:
            res.append((line[pos:m.start()], colour, bold))
        code = m.group(1)
        if code in ("", "0"): colour, bold = FG, False
        elif code == "1": bold = True
        elif code == "2": colour = DIM
        elif code == "32": colour = GREEN
        pos = m.end()
    if pos < len(line):
        res.append((line[pos:], colour, bold))
    return res


def main(out):
    regular = ImageFont.truetype(FONT_PATH, FONT_SIZE, index=0)
    bold = ImageFont.truetype(FONT_PATH, FONT_SIZE, index=1)
    cw = int(regular.getlength("M"))
    ch = FONT_SIZE + 6
    W, H = COLS * cw + 2 * PAD, ROWS * ch + 2 * PAD + 26

    def frame(lines, cursor=True):
        im = Image.new("RGB", (W, H), BG)
        d = ImageDraw.Draw(im)
        for i, c in enumerate([(255, 95, 86), (255, 189, 46), (39, 201, 63)]):
            d.ellipse((PAD + i * 20, 10, PAD + i * 20 + 12, 22), fill=c)
        y = PAD + 26
        for line in lines[-ROWS:]:
            x = PAD
            for text, colour, b in line:
                f = bold if b else regular
                d.text((x, y), text, font=f, fill=colour)
                x += int(f.getlength(text))
            y += ch
        return im

    chunks = capture()
    timed = [(t, spans(l)) for t, l in split_lines(chunks)]
    t0 = timed[0][0]
    frames, durs, shown = [], [], []
    # type the command
    prompt = [("$ ", GREEN, True)]
    for i in range(len(CMD) + 1):
        frames.append(frame(shown + [prompt + [(CMD[:i], FG, False)]])); durs.append(45)
    durs[-1] = 500
    shown.append(prompt + [(CMD, FG, False)])
    prev = t0
    for t, sp in timed:
        wait = max(0.0, t - prev)
        if wait > 0.15 and durs:
            durs[-1] = int(wait * 1000)  # hold the previous frame for the real pause
        shown.append(sp)
        frames.append(frame(shown)); durs.append(60)
        prev = t
    durs[-1] = 4000
    frames[0].save(out, save_all=True, append_images=frames[1:], duration=durs, loop=0, optimize=True, disposal=1)
    print(f"{len(frames)} frames, {sum(durs)/1000:.1f} s, {os.path.getsize(out)/1048576:.2f} MB")


if __name__ == "__main__":
    main(sys.argv[1])
