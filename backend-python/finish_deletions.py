"""Finish previously requested erasures after an interrupted deployment."""
from google.cloud.firestore_v1.base_query import FieldFilter

from appointments import Appointments
from firebase_utils import erase_account, initialize_firebase


def main():
    db = initialize_firebase()
    bookings = Appointments().store
    pending = db.collection("accountDeletions").where(filter=FieldFilter("state", "==", "pending"))
    for snapshot in pending.stream():
        erase_account(db, snapshot.id, bookings)


if __name__ == "__main__":
    main()
