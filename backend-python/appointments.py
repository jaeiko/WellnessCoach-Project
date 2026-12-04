"""Partner-provided appointments. SQLite requires a persistent volume shared by all workers on one host."""

import hmac
import json
import os
import sqlite3
import tempfile
from contextlib import closing
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlsplit
from fastapi import HTTPException


class Appointments:
    def __init__(self, demo=False):
        self.demo = demo
        self.temp = tempfile.TemporaryDirectory() if demo else None
        self.path = (
            Path(self.temp.name) / "bookings.db"
            if demo
            else os.getenv("WELLNESS_BOOKING_DB")
        )
        self.config = os.getenv("WELLNESS_PARTNERS_FILE")
        if self.path:
            with closing(self.connect()) as db:
                db.execute(
                    "CREATE TABLE IF NOT EXISTS bookings(slot TEXT PRIMARY KEY, uid TEXT NOT NULL, note TEXT NOT NULL)"
                )

    def connect(self):
        return sqlite3.connect(self.path, timeout=5)

    def partners(self):
        if self.demo:
            now = datetime.now(timezone.utc)
            current = now.replace(
                minute=(now.minute // 10) * 10, second=0, microsecond=0
            )
            times = [current + timedelta(minutes=i) for i in range(-60, 11, 10)]
            return [
                {
                    "id": "demo",
                    "name": "예약 연습",
                    "qualification": "합성 일정 · 실제 상담 연결 없음",
                    "slots": [
                        {"id": str(int(start.timestamp())), "start": start.isoformat()}
                        for start in times
                    ],
                }
            ]
        if not self.config or not self.path:
            return []
        with open(self.config, encoding="utf-8") as stream:
            return json.load(stream)

    def slots(self):
        result = {}
        for partner in self.partners():
            for slot in partner["slots"]:
                key = partner["id"] + "/" + slot["id"]
                start = datetime.fromisoformat(slot["start"])
                if start.tzinfo is None or key in result:
                    raise ValueError("Invalid partner slot")
                link = slot.get("joinUrl", "")
                if not self.demo and not (
                    urlsplit(link).scheme == "https" and urlsplit(link).hostname
                ):
                    raise ValueError("A partner HTTPS call URL is required")
                result[key] = (partner, start, link)
        return result

    def execute(self, user, action, slot_id="", note=""):
        slots = self.slots()
        if not self.path:
            if action != "list":
                raise HTTPException(404, "상담 일정을 찾을 수 없어요.")
            return {"slots": [], "demo": self.demo}
        now = datetime.now(timezone.utc)
        with closing(self.connect()) as db, db:
            if action != "list":
                if slot_id not in slots:
                    raise HTTPException(404, "상담 일정을 찾을 수 없어요.")
                _, start, link = slots[slot_id]
                db.execute("BEGIN IMMEDIATE")
                owner = db.execute(
                    "SELECT uid FROM bookings WHERE slot=?", (slot_id,)
                ).fetchone()
                if action == "book":
                    if owner and owner[0] != user:
                        raise HTTPException(409, "이미 예약된 시간이에요.")
                    if not owner:
                        if start <= now:
                            raise HTTPException(409, "예약 시간이 지났어요.")
                        db.execute(
                            "INSERT INTO bookings VALUES(?, ?, ?)",
                            (slot_id, user, note),
                        )
                elif not owner or owner[0] != user:
                    raise HTTPException(404, "내 예약을 찾을 수 없어요.")
                elif action == "cancel":
                    db.execute("DELETE FROM bookings WHERE slot=?", (slot_id,))
                elif action == "join":
                    if (
                        not start - timedelta(minutes=10)
                        <= now
                        <= start + timedelta(minutes=60)
                    ):
                        raise HTTPException(
                            409, "예약 10분 전부터 1시간 뒤까지 입장할 수 있어요."
                        )
                    return {"joinUrl": link, "demo": self.demo}
            booked = dict(db.execute("SELECT slot, uid FROM bookings"))
            items = []
            for key, (partner, start, _) in slots.items():
                mine = booked.get(key) == user
                if not mine and (key in booked or start <= now):
                    continue
                if start + timedelta(hours=1) < now:
                    continue
                items.append(
                    dict(
                        id=key,
                        name=partner["name"],
                        qualification=partner["qualification"],
                        start=start.isoformat(),
                        mine=mine,
                    )
                )
            return {
                "slots": sorted(
                    items, key=lambda item: datetime.fromisoformat(item["start"])
                ),
                "demo": self.demo,
            }

    def agenda(self, partner_id, token):
        partner = next((p for p in self.partners() if p["id"] == partner_id), None)
        if (
            not partner
            or not partner.get("rosterToken")
            or not hmac.compare_digest(partner["rosterToken"], token)
        ):
            raise HTTPException(403, "상담사 인증이 필요합니다.")
        with closing(self.connect()) as db:
            items = []
            for slot in partner["slots"]:
                row = db.execute(
                    "SELECT note FROM bookings WHERE slot=?",
                    (partner_id + "/" + slot["id"],),
                ).fetchone()
                if row:
                    items.append(
                        dict(start=slot["start"], joinUrl=slot["joinUrl"], note=row[0])
                    )
        return {"appointments": items}
