"""Atomic slot ownership for server-only Firestore and existing SQLite databases."""
from contextlib import closing
from datetime import datetime, timedelta, timezone
from hashlib import sha256
import sqlite3

from fastapi import HTTPException
from firebase_admin import firestore
from google.api_core.exceptions import AlreadyExists
from google.cloud.firestore_v1.base_query import FieldFilter

from firebase_utils import initialize_firebase, require_active_account


def check_change(current, uid, action, start):
    if action == "book":
        if current and current["uid"] != uid:
            raise HTTPException(409, "이미 예약된 시간이에요.")
        if not current and start <= datetime.now(timezone.utc):
            raise HTTPException(409, "예약 시간이 지났어요.")
    elif not current or current["uid"] != uid:
        raise HTTPException(404, "내 예약을 찾을 수 없어요.")


class SQLiteBookings:
    def __init__(self, path):
        self.path = path
        with closing(self.connect()) as db, db:
            db.execute("CREATE TABLE IF NOT EXISTS bookings(slot TEXT PRIMARY KEY, uid TEXT NOT NULL, note TEXT NOT NULL)")
            db.execute("CREATE TABLE IF NOT EXISTS deleted_accounts(uid TEXT PRIMARY KEY)")

    def connect(self):
        return sqlite3.connect(self.path, timeout=10)

    def rows(self, slots):
        with closing(self.connect()) as db:
            return {slot: {"uid": uid, "note": note} for slot, uid, note in
                    db.execute("SELECT slot, uid, note FROM bookings") if slot in slots}

    def change(self, slot, uid, action, note, start):
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            if db.execute("SELECT 1 FROM deleted_accounts WHERE uid=?", (uid,)).fetchone():
                raise HTTPException(410, "이미 삭제한 계정이에요.")
            row = db.execute("SELECT uid FROM bookings WHERE slot=?", (slot,)).fetchone()
            check_change({"uid": row[0]} if row else None, uid, action, start)
            if action == "book" and not row:
                db.execute("INSERT INTO bookings VALUES(?, ?, ?)", (slot, uid, note))
            elif action == "cancel":
                db.execute("DELETE FROM bookings WHERE slot=?", (slot,))

    def erase_user(self, uid):
        with closing(self.connect()) as db, db:
            db.execute("INSERT OR IGNORE INTO deleted_accounts VALUES(?)", (uid,))
            db.execute("DELETE FROM bookings WHERE uid=?", (uid,))


class FirestoreBookings:
    def collection(self):
        return initialize_firebase().collection("wellnessBookings")

    @staticmethod
    def document_id(slot):
        return sha256(slot.encode("utf-8")).hexdigest()

    def rows(self, slots):
        if not slots:
            return {}
        collection = self.collection()
        refs = [collection.document(self.document_id(slot)) for slot in slots]
        result = {}
        for i in range(0, len(refs), 100):
            for snapshot in initialize_firebase().get_all(refs[i:i+100]):
                if snapshot.exists:
                    data = snapshot.to_dict()
                    result[data["slot"]] = data
        return result

    def change(self, slot, uid, action, note, start):
        db = initialize_firebase()
        ref = self.collection().document(self.document_id(slot))

        @firestore.transactional
        def change(transaction, try_create):
            require_active_account(db, uid, transaction)
            # Competing first-time bookings should not all hold a read lock on
            # the empty slot before asking to write it. create() grants it once.
            if try_create and action == "book" and start > datetime.now(timezone.utc):
                current = None
            else:
                current = ref.get(transaction=transaction).to_dict()
                check_change(current, uid, action, start)
            if action == "book" and not current:
                transaction.create(ref, {"slot": slot, "uid": uid, "note": note, "start": start,
                                         "expiresAt": start + timedelta(days=30)})
            elif action == "cancel":
                transaction.delete(ref)

        try:
            change(db.transaction(), try_create=True)
        except AlreadyExists:
            # Re-read the owner for an idempotent retry or an occupied slot.
            change(db.transaction(), try_create=False)

    def erase_user(self, uid):
        db = initialize_firebase()

        @firestore.transactional
        def remove_if_owned(transaction, ref):
            data = ref.get(transaction=transaction).to_dict()
            if data and data.get("uid") == uid:
                transaction.delete(ref)

        for snapshot in self.collection().where(filter=FieldFilter("uid", "==", uid)).stream():
            remove_if_owned(db.transaction(), snapshot.reference)
