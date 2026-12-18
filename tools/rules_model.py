#!/usr/bin/env python3
"""Independent oracle for the winter rooms.

Uses fixed byte records and direct edits, never reads Kotlin or game data. Check the
entire graph of the first three rooms, the tower's props with three optical outcomes,
and the complete local optics tables. --compare checks every labelled transition and
ray via the graph hashes in the actual JUnit XML, not just the example solutions.
"""

import argparse
import hashlib
import re
import xml.etree.ElementTree as ET
from collections import deque
from pathlib import Path

# Each object is 5 * position + state. The single-byte position here already includes
# the factor of five. Zero denotes a physically missing item.
(ABSENT, BOX, POT, DISH, TREE, BASKET, DRAIN, PLATE, STAND, LOAD, DRIP,
 WELL, RACK, FIRE, AXLE, PRESS, TURN, NW, N, NE, W, M, E, SW, S, SE) = range(0, 130, 5)
REST_GOLD, REST_BLUE = 130, 135
DRY, WATER, ICE, SLASH, BACK = range(5)
SEED, APPLE, JUG, COG, BRASS, GLASS, TROUGH, BOARD, WHEEL, BRAKE = range(10)
POT_LIVE, DIVERTED, WOUND, LOWERED, THAWED = 1, 2, 4, 8, 16
FOLDED, FLOODED = 1, 2
PAST, TODAY, TOMORROW, HOME = range(4)
DAYS = range(3)
DAY, FLAGS, HELD, CONTENT, SOURCE = range(5)
ORCHARD, SNOW, GEAR, HUB = "ORCHARD", "SNOW", "GEAR", "HUB"


def cell(day, item):
    return 4 + 6 * day + item


def deck(day):
    return 10 + 6 * day


def initial(level):
    board = bytearray(23)
    board[FLAGS] = POT_LIVE
    for d in DAYS:
        board[deck(d)] = FOLDED
        if level in (SNOW, GEAR) or (level == HUB and d > PAST):
            board[cell(d, JUG)] = STAND
        if (level == GEAR and d > PAST) or (level == HUB and d == TOMORROW):
            board[cell(d, COG)] = RACK + ICE
    if level != GEAR:
        board[cell(TOMORROW, APPLE)] = TREE
    if level == SNOW:
        board[deck(PAST)] |= FLOODED
    if level == HUB:
        board[cell(TOMORROW, BRASS)] = SW + BACK
        board[cell(TOMORROW, GLASS)] = NE + SLASH
    return bytes(board)


# Source (x, y), direction, receiver, thermal latch and edges absent from the grid.
# Row index grows down. The ledge below row 0 in the third study retracts after thaw.
UP, RIGHT, DOWN, LEFT = range(4)
STEP = ((0, -1), (1, 0), (0, 1), (-1, 0))
BEND = {SLASH: (RIGHT, UP, LEFT, DOWN), BACK: (LEFT, DOWN, RIGHT, UP)}
RACKS = (
    ((1, -1), DOWN, (3, 1), None, None),
    ((-1, 0), RIGHT, (3, 2), None, {(1, 1), (1, 2)}),
    ((1, -1), DOWN, (0, 3), (3, 0), {(1, 0), (1, 1)}),
    ((2, -1), DOWN, (1, 3), (0, 3), {(2, 1), (2, 2)}),
    ((3, 2), LEFT, (-1, 0), None, {(0, 0), (0, 1)}),
)


def beam(rack, hot, a, b):
    origin, direction, goal, heat, barrier = RACKS[rack]
    mirrors = {(q - NW) // 5: q % 5 for q in (a, b) if NW <= q < REST_GOLD}
    if rack == 2 and hot:
        barrier = None
    points = [origin]
    while len(points) <= 37:
        x, y = points[-1]
        dx, dy = STEP[direction]
        x += dx
        y += dy
        points.append((x, y))
        if barrier and set(points[-2:]) == barrier:
            return 4, points
        if x not in DAYS or y not in DAYS:
            if heat and not hot:
                return (2 if (x, y) == heat else 0), points
            return int((x, y) == goal), points
        angle = mirrors.get(3 * y + x)
        if angle:
            direction = BEND[angle][direction]
    raise ValueError("non-terminating light ray")


def optics():
    records = []
    count = 0
    for rack in range(5):
        # Both tower mirrors are captive. A study mirror has its own rest off the beam.
        def positions(which):
            places = list(range(NW, SE + 1, 5))
            if rack < 3:
                places.append(REST_GOLD if which == BRASS else REST_BLUE)
            return places

        def options(which):
            return [0] + [slot + side for slot in positions(which) for side in (SLASH, BACK)]

        for a in options(BRASS):
            for b in options(GLASS):
                if a and a // 5 == b // 5:
                    continue
                moves = []
                for which, pos, mate in ((BRASS, a, b), (GLASS, b, a)):
                    if not pos:
                        continue
                    for slot in [TURN] + positions(which):
                        if slot == pos // 5 * 5:
                            continue
                        if slot == TURN:
                            new, other = pos + (1 if pos % 5 == SLASH else -1), mate
                        else:
                            new, other = slot + pos % 5, mate
                            if mate // 5 == slot // 5:
                                if pos >= REST_GOLD:
                                    continue
                                other = pos // 5 * 5 + mate % 5
                        pair = (new, other) if which == BRASS else (other, new)
                        moves.append(bytes((which, slot // 5, *pair)))
                packed = bytes([len(moves)]) + b"".join(sorted(moves))
                for hot in (0, 1):
                    flag, path = beam(rack, hot, a, b)
                    line = bytes((rack, hot, a, b, flag, len(path)))
                    points = bytes(i + 1 for xy in path for i in xy)
                    records.append(line + points + packed)
                    count += len(moves)
    return signature(records, count)


def gates(level, s):
    yes = []
    for d in DAYS:
        apple = s[cell(d, APPLE)]
        if level == ORCHARD:
            open_now = apple == BASKET and (not d or not s[FLAGS] & POT_LIVE)
        elif level == SNOW:
            open_now = s[deck(d)] == FLOODED and (d < TOMORROW or apple == DRAIN)
        elif level == GEAR:
            if d == TOMORROW:
                open_now = s[FLAGS] & LOWERED
            else:
                weight = s[cell(d, JUG)] == LOAD + WATER and s[cell(d, COG)] != AXLE
                open_now = s[FLAGS] & WOUND and (d == PAST or weight)
        elif d == PAST:
            open_now = apple == BASKET
        elif d == TODAY:
            open_now = (not s[FLAGS] & POT_LIVE and s[cell(d, JUG)] == LOAD + WATER
                        and s[cell(d, COG)] == AXLE)
        else:
            ray = beam(4 if s[DAY] >= TOMORROW else 3, bool(s[FLAGS] & THAWED),
                       s[cell(d, BRASS)], s[cell(d, GLASS)])
            open_now = apple == DRAIN and s[deck(d)] & FLOODED and ray[0] == 1
        if open_now:
            yes.append(1 << d)
    return sum(yes)


def controls(level, s):
    # The switches are not portable. Their side effects can cross the boundaries of
    # different kinds of objects, unlike picking an item up and placing it down.
    if level in (ORCHARD, HUB):
        t = bytearray(s)
        t[FLAGS] ^= POT_LIVE
        planted = t[FLAGS] & POT_LIVE
        for d in DAYS:
            put(t, d, APPLE, TREE if planted and d == TOMORROW else ABSENT)
        yield (PAST, SEED, POT if planted else DISH, 0), t
    if level == HUB:
        t = bytearray(s)
        t[FLAGS] ^= DIVERTED
        pos = cell(TODAY, JUG)
        if t[pos] in (STAND, STAND + WATER):
            t[pos] = STAND + (WATER if t[FLAGS] & DIVERTED else 0)
        yield (PAST, TROUGH, PRESS, 0), t
    if level == SNOW:
        t = bytearray(s)
        t[FLAGS] ^= DIVERTED
        cup = t[FLAGS] & DIVERTED
        for d in DAYS:
            t[cell(d, APPLE)] = TREE if not cup and d == TOMORROW else ABSENT
            if t[cell(d, JUG)]:
                t[cell(d, JUG)] = STAND + int(d == TODAY and bool(cup))
            t[deck(d)] &= FOLDED
            if level == SNOW and (d == PAST or d == TODAY and cup):
                t[deck(d)] |= FLOODED
        yield (PAST, TROUGH, PRESS, 0), t
    if level == SNOW:
        for d in DAYS:
            t = bytearray(s)
            folded = FOLDED ^ (s[deck(d)] & FOLDED)
            for next_day in range(d, 3):
                t[deck(next_day)] = (s[deck(next_day)] & FLOODED) | folded
            yield (d, BOARD, PRESS, 0), t
    if level == GEAR:
        if s[cell(PAST, COG)] == AXLE:
            t = bytearray(s)
            t[FLAGS] |= WOUND
            yield (PAST, WHEEL, PRESS, 0), t
        if s[DAY] == TOMORROW:
            t = bytearray(s)
            t[FLAGS] |= LOWERED
            yield (TOMORROW, BRAKE, PRESS, 0), t


def sockets(level, d):
    if level == ORCHARD:
        yield APPLE, (BASKET, PLATE)
    if level == SNOW:
        yield APPLE, (PLATE, DRAIN) if d == TOMORROW else (PLATE,)
        yield JUG, (STAND, WELL) if d == TOMORROW else (STAND,)
    if level == GEAR:
        yield COG, (RACK, FIRE, AXLE) if d == PAST else (RACK, AXLE)
        yield JUG, ((STAND, DRIP), (STAND, LOAD), (STAND,))[d]
    if level == HUB:
        if d != TODAY:
            yield APPLE, (PLATE, BASKET if d == PAST else DRAIN)
        if d != PAST:
            yield COG, (RACK, AXLE) if d == TODAY else (RACK,)
            yield JUG, (STAND, LOAD if d == TODAY else WELL)


def objects(level, s):
    for d in DAYS:
        for what, positions in sockets(level, d):
            at = cell(d, what)
            current = s[at]
            locked = what == COG and level == HUB and current == RACK + ICE
            if current and not s[HELD] and not locked:
                t = bytearray(s)
                t[HELD:SOURCE+1] = bytes((what, current, d))
                yield (d, what, BOX, 0), t
            for unbox in (0, 1):
                if unbox:
                    if s[HELD] != what or (d != s[SOURCE] and current):
                        continue
                    item = s[CONTENT]
                elif current:
                    item = current
                else:
                    continue
                for place in positions:
                    if not unbox and item // 5 == place // 5:
                        continue
                    t = bytearray(s)
                    if unbox:
                        t[HELD:SOURCE+1] = bytes(3)
                    if what == APPLE:
                        for nxt in range(d, 3):
                            put(t, nxt, APPLE, place if d == nxt or level != HUB else ABSENT)
                    elif what == JUG:
                        water = item % 5
                        target = place
                        if place == DRIP:
                            if not s[FLAGS] & THAWED:
                                continue
                            water, target = WATER, STAND
                        if place == WELL:
                            if not water:
                                continue
                            target, water = STAND, DRY
                            t[deck(d)] &= FOLDED
                            if t[cell(d, APPLE)] == DRAIN:
                                t[deck(d)] |= FLOODED
                        if level == HUB and d == TODAY and place == STAND and s[FLAGS] & DIVERTED:
                            water = WATER
                        t[at] = target + water
                        for nxt in range(d + 1, 3):
                            t[cell(nxt, JUG)] = STAND
                    else:
                        state = item % 5
                        if state == ICE:
                            if level == HUB or place == AXLE:
                                continue
                            if place == FIRE:
                                state = DRY
                                t[FLAGS] |= THAWED
                                if t[cell(PAST, JUG)]:
                                    t[cell(PAST, JUG)] = STAND + WATER
                        t[at] = place + state
                        for nxt in range(d + 1, 3):
                            dest = RACK if place == FIRE else place
                            t[cell(nxt, COG)] = ABSENT if level == HUB else dest + state
                    yield (d, what, place, unbox), t


def put(s, d, what, val):
    i = cell(d, what)
    if what == APPLE and s[i] == DRAIN and val != DRAIN:
        s[deck(d)] &= FOLDED
    s[i] = val


def transitions(level, s, mask):
    if s[DAY] == HOME:
        return
    if mask & (1 << s[DAY]):
        yield bytes([3, 0, 0, 0]), bytes([s[0] + 1]) + s[1:]
    for generate in (controls, objects):
        for (d, which, place, outside), after in generate(level, s):
            if after[HELD]:
                for k in range(after[SOURCE], 3):
                    put(after, k, after[HELD], ABSENT)
            if after != s:
                yield bytes([d, which, place // 5, outside]), bytes(after)
    if level == HUB:
        # Canonical configurations reachable by turning and exchanging the real mirrors.
        t = bytearray(s)
        a, b = cell(TOMORROW, BRASS), cell(TOMORROW, GLASS)
        if not s[FLAGS] & THAWED:
            assert s[DAY] < TOMORROW
            t[a] = NW + SLASH
            assert beam(3, False, t[a], t[b])[0] == 2
            t[cell(TOMORROW, COG)] = RACK
            t[FLAGS] |= THAWED
            action = 1
        elif t[a] == NW + SLASH:
            t[a], t[b] = SE + BACK, NE + BACK
            assert beam(4, True, t[a], t[b])[0] == 1
            action = 2
        else:
            t[a], t[b] = NW + SLASH, NE + SLASH
            action = 3
        yield bytes([3, action, 0, 0]), bytes(t)


def signature(records, edges):
    digest = hashlib.sha256()
    for row in sorted(records):
        digest.update(row)
    return len(records), edges, digest.hexdigest()


def search(level):
    start = initial(level)
    queue, seen = deque([start]), {start}
    records, count = [], 0
    while queue:
        here = queue.popleft()
        mask = gates(level, here)
        moves = []
        for action, state in transitions(level, here, mask):
            moves.append(action + state)
            if state not in seen:
                seen.add(state)
                queue.append(state)
        count += len(moves)
        records.append(here + bytes((mask, len(moves))) + b"".join(sorted(moves)))
    return signature(records, count)


def compare(folder, expected):
    paths = list(folder.glob("TEST-*.RelayExhaustiveTest.xml"))
    if len(paths) != 1:
        raise SystemExit(f"Expected one RelayExhaustiveTest XML in {folder}")
    suite = ET.parse(paths[0]).getroot()
    if any(int(suite.get(k, 0)) for k in ("errors", "failures", "skipped")):
        raise SystemExit("JVM exhaustive tests did not all pass")
    jvm = {}
    for label, size, edges, digest in re.findall(r"RULES (\w+) (\d+) (\d+) ([0-9a-f]{64})", suite.findtext("system-out") or ""):
        if label in jvm:
            raise SystemExit(f"Duplicate JVM record for {label}")
        jvm[label] = int(size), int(edges), digest
    if jvm != expected:
        for key in sorted(set(jvm) | set(expected)):
            if jvm.get(key) != expected.get(key):
                print("DIFF", key, "Kotlin", jvm.get(key), "Python", expected.get(key))
        raise SystemExit("Unexpected graph differences")
    print(f"Verified all {len(jvm)} independent graph/optics digests.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compare", type=Path, help="e.g. app/build/test-results/testDebugUnitTest")
    args = parser.parse_args()
    reports = {level: search(level) for level in (ORCHARD, SNOW, GEAR, HUB)}
    reports["OPTICS"] = optics()
    for label, result in reports.items():
        print("RULES", label, *result)
    if args.compare:
        compare(args.compare, reports)
