import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import firebase_admin
from google.auth import identity_pool
from firebase_utils import firebase_app
from check_firebase import check


class FirebaseConfiguration(unittest.TestCase):
    def test_workload_identity_file_and_explicit_target_are_supported(self):
        with TemporaryDirectory() as directory:
            folder = Path(directory)
            token_file = folder / "subject"
            token_file.write_text("fixture")
            config = folder / "identity.json"
            config.write_text(json.dumps({
                "type": "external_account",
                "audience": "//iam.googleapis.com/projects/123/locations/global/workloadIdentityPools/test/providers/test",
                "subject_token_type": "urn:ietf:params:oauth:token-type:jwt",
                "token_url": "https://sts.googleapis.com/v1/token",
                "credential_source": {"file": str(token_file)},
            }))
            with patch.dict(os.environ, GOOGLE_APPLICATION_CREDENTIALS=str(config),
                            GOOGLE_CLOUD_PROJECT="fixture-host", WELLNESS_FIREBASE_PROJECT="fixture-target"):
                app = firebase_app()
                try:
                    self.assertIsInstance(app.credential.get_credential(), identity_pool.Credentials)
                    self.assertEqual(app.project_id, "fixture-target")
                    self.assertIs(app, firebase_app())
                    with self.assertRaisesRegex(ValueError, "project"):
                        check("different-target")
                finally:
                    firebase_admin.delete_app(app)
