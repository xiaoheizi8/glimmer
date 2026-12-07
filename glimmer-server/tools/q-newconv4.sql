SELECT conversation_id, count(*) AS n FROM message WHERE conversation_id >= 15 GROUP BY 1
