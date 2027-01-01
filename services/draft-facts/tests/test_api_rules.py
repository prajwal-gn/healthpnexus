from tests.test_drafts import URL, client, token


def test_versioned_path_works_and_keeps_the_request_id():
    response = client().post(URL.replace("/api/", "/api/v1/"), headers={**token(), "X-Request-Id": "req_test1"})
    assert response.status_code == 201
    assert response.headers["X-Request-Id"] == "req_test1"


def test_errors_have_the_shared_shape():
    response = client().post(URL.replace("/api/", "/api/v1/"))
    assert response.status_code == 401
    error = response.json()["error"]
    assert error["code"] == "unauthenticated"
    assert error["requestId"] == response.headers["X-Request-Id"]


def test_a_reason_from_the_service_is_kept():
    response = client(status="superseded").post(URL, headers=token())
    assert response.status_code == 409
    assert response.json()["error"]["message"] == "A newer version of this document exists"
