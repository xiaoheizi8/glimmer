SELECT conversation_id, count(*) AS n FROM message WHERE conversation_id >= 15 GROUP BY 1; SELECT id, persona_code, title, message_count FROM conversation WHERE user_id = 2 ORDER BY id DESC LIMIT 2
