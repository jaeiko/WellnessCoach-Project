# firebase_utils.py

import firebase_admin
from firebase_admin import firestore
from datetime import datetime, timedelta, timezone
import os
from fastapi import HTTPException


from threading import Lock
from firebase_admin import auth

_app_lock = Lock()


def firebase_app():
    with _app_lock:
        try:
            return firebase_admin.get_app()
        except ValueError:
            project = os.getenv("WELLNESS_FIREBASE_PROJECT")
            # ADC supports attached service accounts, workload identity and key files.
            return firebase_admin.initialize_app(options={"projectId": project} if project else None)


def initialize_firebase():
    return firestore.client(firebase_app())


def verify_user_token(token):
    return auth.verify_id_token(token, app=firebase_app(), check_revoked=True)


def verify_deletion_token(token):
    identity = auth.verify_id_token(token, app=firebase_app())
    marker = initialize_firebase().collection("accountDeletions").document(identity["uid"])
    return identity if marker.get().exists else verify_user_token(token)


def require_active_account(db, uid, transaction=None):
    marker = db.collection("accountDeletions").document(uid)
    if marker.get(transaction=transaction).exists:
        raise HTTPException(410, "삭제 중이거나 이미 삭제한 계정이에요.")


def history_expiry():
    return datetime.now(timezone.utc) + timedelta(days=30)


def set_user_data(db, uid, ref, data, *, merge=False):
    @firestore.transactional
    def write(transaction):
        require_active_account(db, uid, transaction)
        transaction.set(ref, data, merge=merge)

    write(db.transaction())


def erase_account(db, uid, bookings):
    # A committed marker prevents in-flight chat, survey and booking transactions
    # from writing data back after erasure. Pending markers never expire.
    marker = db.collection("accountDeletions").document(uid)
    marker.set({"state": "pending", "requestedAt": firestore.SERVER_TIMESTAMP})
    bookings.erase_user(uid)
    from booking_store import FirestoreBookings
    if not isinstance(bookings, FirestoreBookings):
        FirestoreBookings().erase_user(uid)
    user = db.collection("users").document(uid)
    for collection in user.collections():
        # Recursive collection queries include messages under missing session parents.
        while docs := list(collection.recursive().select([]).limit(250).stream()):
            batch = db.batch()
            for doc in docs:
                batch.delete(doc.reference)
            batch.commit()
    user.delete()
    try:
        auth.delete_user(uid, app=firebase_app())
    except auth.UserNotFoundError:
        pass
    marker.set({"state": "complete", "expiresAt": datetime.now(timezone.utc) + timedelta(days=1)})


def save_analysis_json(db, user_id: str, session_id: str, analysis_data: dict):
    ref = db.collection("users").document(user_id).collection("analysis_history").document()
    set_user_data(db, user_id, ref, {**analysis_data, "timestamp": firestore.SERVER_TIMESTAMP, "expiresAt": history_expiry()})


def get_user_status(db, user_id: str) -> str:
    """
    Firestore에서 사용자의 현재 대화 상태를 가져옵니다.
    상태가 없으면 'NEEDS_ANALYSIS'를 기본값으로 반환합니다.
    """
    doc_ref = db.collection('users').document(user_id)
    doc = doc_ref.get()
    if doc.exists:
        # to_dict()의 get 메서드를 사용하여 'status' 키가 없을 경우 기본값 반환
        return doc.to_dict().get('status', 'NEEDS_ANALYSIS')
    else:
        # 사용자가 아예 존재하지 않는 경우
        return 'NEEDS_ANALYSIS'
    

def update_user_status(db, user_id: str, new_status: str):
    """
    Firestore에서 사용자의 대화 상태를 업데이트(변경)합니다.
    """
    doc_ref = db.collection('users').document(user_id)
    # set 메서드에 merge=True를 사용하여 다른 필드는 유지하고 status 필드만 추가/수정
    set_user_data(db, user_id, doc_ref, {'status': new_status}, merge=True)


def get_user_profile(db, user_id: str) -> dict | None:
    """
    Firestore에서 사용자 프로필 정보를 가져옵니다. 없으면 None을 반환합니다.
    """
    doc_ref = db.collection('users').document(user_id)
    doc = doc_ref.get()
    if doc.exists and doc.to_dict().get('profile'):
        return doc.to_dict()['profile']
    else:
        # 프로필이 없으면 None을 반환
        return None


def save_conversation_turn(db, user_id: str, session_id: str, user_query: str, ai_response: str):
    """
    한 턴의 대화(사용자 질문 + AI 답변)를 Firestore에 저장합니다.
    """
    doc_ref = db.collection('users').document(user_id).collection('sessions').document(
        session_id).collection('conversation_history').document()
    turn_data = {
        'user_id': user_id,
        'user_query': user_query,
        'ai_response': ai_response,
        'timestamp': firestore.SERVER_TIMESTAMP,
        'expiresAt': history_expiry(),
    }
    set_user_data(db, user_id, doc_ref, turn_data)


def get_conversation_history(db, user_id: str, limit: int = 10, session_id: str | None = None) -> list:
    """Return oldest-to-newest complete turns within this user's session."""
    if session_id is None:
        raise ValueError("session_id is required")
    docs = (db.collection('users').document(user_id).collection('sessions')
            .document(session_id).collection('conversation_history')
            .order_by('timestamp', direction=firestore.Query.DESCENDING).limit(limit).stream())
    turns = []
    for doc in docs:
        data = doc.to_dict()
        ai_text = data.get('ai_response', '')
        try:
            from server import parse_response
            ai_text, _ = parse_response(ai_text)
        except (ValueError, TypeError):
            continue
        turns.append([f"User: {data.get('user_query', '')}", f"AI: {ai_text}"])
    return [line for turn in reversed(turns) for line in turn]


def daily_survey(db, user, day, session, action, reply):
    from survey import transition
    ref = db.collection("users").document(user).collection("surveys").document("daily_v1_" + day)

    @firestore.transactional
    def change(transaction):
        require_active_account(db, user, transaction)
        original = ref.get(transaction=transaction).to_dict() or {}
        state, notice = transition(original, session, action, reply)
        if state != original:
            transaction.set(ref, {**state, "expiresAt": history_expiry()})
        return state, notice

    return change(db.transaction())
