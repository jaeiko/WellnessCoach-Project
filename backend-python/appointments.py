"""Partner-provided schedules, reviews and time-limited call admission."""

import hmac
import json
import os
import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlsplit
from fastapi import HTTPException
from booking_store import FirestoreBookings, SQLiteBookings


class Appointments:
    def __init__(self, demo=False, store=None):
        self.demo = demo
        self.temp = tempfile.TemporaryDirectory() if demo else None
        self.path = (
            Path(self.temp.name) / "bookings.db"
            if demo
            else os.getenv("WELLNESS_BOOKING_DB")
        )
        self.config = os.getenv("WELLNESS_PARTNERS_FILE")
        self.store = store or (SQLiteBookings(self.path) if self.path else FirestoreBookings())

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
        if not self.config:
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
        now = datetime.now(timezone.utc)
        if action != "list":
            if slot_id not in slots:
                raise HTTPException(404, "상담 일정을 찾을 수 없어요.")
            _, start, link = slots[slot_id]
            self.store.change(slot_id, user, action, note, start)
            if action == "join":
                if not start - timedelta(minutes=10) <= now <= start + timedelta(hours=1):
                    raise HTTPException(409, "예약 10분 전부터 1시간 뒤까지 입장할 수 있어요.")
                return {"joinUrl": link, "demo": self.demo}

        relevant = {key: value for key, value in slots.items() if value[1] + timedelta(hours=1) >= now}
        booked = self.store.rows(relevant)
        items = []
        for key, (partner, start, _) in relevant.items():
            mine = booked.get(key, {}).get("uid") == user
            if not mine and (key in booked or start <= now):
                continue
            items.append(dict(id=key, name=partner["name"], qualification=partner["qualification"],
                              start=start.isoformat(), mine=mine))
        return {"slots": sorted(items, key=lambda entry: datetime.fromisoformat(entry["start"])), "demo": self.demo}

    def agenda(self, partner_id, token):
        partner = next((p for p in self.partners() if p["id"] == partner_id), None)
        if (
            not partner
            or not partner.get("rosterToken")
            or not hmac.compare_digest(partner["rosterToken"], token)
        ):
            raise HTTPException(403, "상담사 인증이 필요합니다.")
        slots = {partner_id + "/" + slot["id"]: slot for slot in partner["slots"]}
        rows = self.store.rows(slots)
        return {"appointments": [
            dict(start=slot["start"], joinUrl=slot["joinUrl"], note=rows[key]["note"])
            for key, slot in slots.items() if key in rows
        ]}
