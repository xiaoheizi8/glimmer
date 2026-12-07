SELECT conversation_id, count(*) FROM message WHERE conversation_id >= 15 GROUP BY 1
