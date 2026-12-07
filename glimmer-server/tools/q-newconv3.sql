SELECT conversation_id, count(*) AS n FROM message GROUP BY 1 ORDER BY 1 DESC LIMIT 4
