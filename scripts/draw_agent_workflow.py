#!/usr/bin/env python3
"""Generate the software factory agent workflow diagram as an SVG."""

from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "docs" / "agent-workflow.svg"

WIDTH, HEIGHT = 1240, 1570


def esc(value: str) -> str:
    return (value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;"))


def text(x: int, y: int, lines: list[str], *, size: int = 17,
         weight: str = "400", color: str = "#172033", anchor: str = "middle") -> str:
    spans = []
    for index, line in enumerate(lines):
        dy = 0 if index == 0 else size + 5
        spans.append(f'<tspan x="{x}" dy="{dy}">{esc(line)}</tspan>')
    return (f'<text x="{x}" y="{y}" text-anchor="{anchor}" '
            f'font-family="Inter,Arial,sans-serif" font-size="{size}" '
            f'font-weight="{weight}" fill="{color}">{"".join(spans)}</text>')


def box(x: int, y: int, w: int, h: int, title: str, subtitle: str,
        fill: str = "#ffffff", stroke: str = "#526581") -> str:
    return (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="14" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="2"/>'
            + text(x + w // 2, y + 34, [title], size=18, weight="700")
            + text(x + w // 2, y + 60, [subtitle], size=14, color="#526078"))


def arrow(x1: int, y1: int, x2: int, y2: int, *, color: str = "#526581",
          label: str | None = None, label_x: int | None = None,
          label_y: int | None = None) -> str:
    result = (f'<path d="M {x1} {y1} L {x2} {y2}" fill="none" '
              f'stroke="{color}" stroke-width="2.5" marker-end="url(#arrow)"/>')
    if label:
        result += text(label_x or (x1 + x2) // 2, label_y or (y1 + y2) // 2,
                       [label], size=13, weight="600", color=color)
    return result


svg = [
    f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" height="{HEIGHT}" viewBox="0 0 {WIDTH} {HEIGHT}">',
    '<defs><marker id="arrow" markerWidth="10" markerHeight="8" refX="9" refY="4" orient="auto"><path d="M0,0 L10,4 L0,8 z" fill="#526581"/></marker></defs>',
    '<rect width="100%" height="100%" fill="#f5f7fb"/>',
    text(WIDTH // 2, 48, ["AI Software Factory — Agent Workflow"], size=26, weight="700"),
    text(WIDTH // 2, 78, ["Verified E8 pre-flight gate · Sequential per run · Max 2 activities across runs · Quality failures loop to developers."], size=15, color="#526078"),
    # Requirement gathering and confirmation gate.
    box(390, 105, 460, 78, "User describes an app", "Initial brief"),
    box(390, 220, 460, 92, "Requirement-gatherer", "Chat · clarify · maintain requirements draft", "#e8f1ff", "#3973c6"),
    box(390, 350, 460, 92, "Review requirements", "Edit summary · resolve questions · inspect assumptions", "#fff8e6", "#bd8b16"),
    '<polygon points="620,480 765,540 620,600 475,540" fill="#fff1dc" stroke="#bd8b16" stroke-width="2"/>',
    text(620, 535, ["User explicitly", "confirms?"], size=17, weight="700"),
    arrow(620, 183, 620, 220),
    arrow(620, 312, 620, 350),
    arrow(620, 442, 620, 480),
    # Clarification path.
    '<path d="M 475 540 L 300 540 L 300 266 L 390 266" fill="none" stroke="#bd8b16" stroke-width="2.5" marker-end="url(#arrow)"/>',
    text(290, 520, ["No: continue chat / edit"], size=13, weight="600", color="#8b6814", anchor="end"),
    # Planned deliverability gate, followed by the existing build workflow.
    box(390, 650, 460, 86, "E8 · Pre-flight check", "Map each requirement to verified capability and setup", "#fff8e6", "#bd8b16"),
    box(900, 647, 300, 92, "Not deliverable yet", "Explain blockers · stop before planning", "#fff1dc", "#c45b42"),
    box(390, 775, 460, 76, "E2B · Planner", "Confirmed snapshot → implementation plan + API contract", "#eef8f1", "#43885b"),
    box(390, 880, 460, 76, "E3A · tester · test-first", "Write tests from plan, API contract, acceptance criteria", "#f2edff", "#7554ad"),
    box(390, 980, 460, 74, "E3B-S1 · workspace setup", "Versioned CRUD template · install test harnesses · preserve E3A tests", "#fff8e6", "#bd8b16"),
    box(390, 1080, 460, 80, "E3B · backend-dev", "Spring Boot API · shared contract · migrations", "#eaf6ef", "#43885b"),
    box(390, 1180, 460, 80, "E3B · frontend-dev", "React screens · forms · API integration", "#eaf6ef", "#43885b"),
    box(390, 1280, 460, 80, "E4 / E9 · run generated app journeys", "Build · unit · integration · Playwright feature E2E", "#f2edff", "#7554ad"),
    arrow(620, 600, 620, 650, color="#43885b", label="Yes", label_x=650, label_y=628),
    arrow(850, 693, 900, 693, color="#c45b42", label="Blocked", label_x=875, label_y=676),
    arrow(620, 736, 620, 775, color="#43885b", label="Ready", label_x=665, label_y=762),
    arrow(620, 851, 620, 880),
    arrow(620, 956, 620, 980),
    arrow(620, 1054, 620, 1080),
    arrow(620, 1160, 620, 1180),
    arrow(620, 1260, 620, 1280),
    # Feedback path from checks back to both developers (bounded retries).
    '<path d="M 390 1320 L 80 1320 L 80 1120 L 390 1120" fill="none" stroke="#c45b42" stroke-width="2.5" marker-end="url(#arrow)"/>',
    '<path d="M 850 1320 L 1160 1320 L 1160 1220 L 850 1220" fill="none" stroke="#c45b42" stroke-width="2.5" marker-end="url(#arrow)"/>',
    text(80, 1297, ["Fail: repair backend"], size=13, weight="600", color="#a34430", anchor="start"),
    text(1160, 1297, ["Fail: repair frontend"], size=13, weight="600", color="#a34430", anchor="end"),
    text(620, 1490, ["Pass → package project and show results  ·  Repair limit reached → report failure"], size=14, weight="600", color="#526078"),
    '</svg>',
]

OUTPUT.parent.mkdir(parents=True, exist_ok=True)
OUTPUT.write_text("\n".join(svg) + "\n", encoding="utf-8")
print(f"Wrote {OUTPUT}")
