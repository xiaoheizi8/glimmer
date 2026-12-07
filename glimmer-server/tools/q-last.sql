SELECT id, conversation_id, role, left(encode(content_enc,'hex'),16) AS kid, created_at FROM message ORDER BY id DESC LIMIT 4
