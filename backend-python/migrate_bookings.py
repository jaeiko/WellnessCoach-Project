"""Copy legacy SQLite reservations to Firestore without changing existing owners or notes."""
import argparse
from contextlib import closing
from datetime import datetime, timedelta, timezone
from pathlib import Path
import sqlite3
from firebase_admin import firestore

from appointments import Appointments
from booking_store import FirestoreBookings
from firebase_utils import initialize_firebase, require_active_account


def migrate(source, *, apply=False):
    db = initialize_firebase()
    destination = FirestoreBookings()
    slots = Appointments(store=destination).slots()
    count = {"new": 0, "existing": 0}
    with closing(sqlite3.connect(Path(source).resolve().as_uri() + "?mode=ro", uri=True)) as sql:
        sql.execute("BEGIN")
        for slot, uid, note in sql.execute("SELECT slot, uid, note FROM bookings"):
            ref = destination.collection().document(destination.document_id(slot))
            record = {"slot": slot, "uid": uid, "note": note}

            @firestore.transactional
            def copy_entry(transaction):
                require_active_account(db, uid, transaction)
                existing = ref.get(transaction=transaction).to_dict()
                if existing is not None:
                    if any(existing.get(k) != v for k, v in record.items()):
                        raise ValueError("A destination reservation differs from its source. Reconcile before switching stores.")
                    return "existing"
                if apply:
                    start = slots[slot][1] if slot in slots else None
                    expiry = (start or datetime.now(timezone.utc)) + timedelta(days=30)
                    transaction.create(ref, {**record, "start": start, "expiresAt": expiry})
                return "new"

            count[copy_entry(db.transaction())] += 1
    return count


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sqlite_file")
    parser.add_argument("--apply", action="store_true", help="Write new Firestore documents after the dry run.")
    args = parser.parse_args()
    print(migrate(args.sqlite_file, apply=args.apply))
