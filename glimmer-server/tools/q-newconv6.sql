SELECT max(id) AS max_msg_id, count(*) FILTER (WHERE conversation_id >= 15) AS new_conv_msgs FROM message
