#!/bin/sh
set -eu

APP_PORT="${PORT:-8088}"

java -XX:TieredStopAtLevel=1 -jar /app/app.jar \
	--server.port="$APP_PORT" \
	--spring.main.lazy-initialization=true \
	--spring.profiles.active=vercel &
APP_PID=$!

stop_app() {
	kill "$APP_PID" 2>/dev/null || true
	wait "$APP_PID" 2>/dev/null || true
}
trap stop_app INT TERM

# Vercel chỉ đợi TCP; mở HTTP trước khi chạy tác vụ upgrade để tránh timeout.
attempt=0
until curl -sS --max-time 2 -o /dev/null "http://127.0.0.1:${APP_PORT}/actuator/health"; do
	if ! kill -0 "$APP_PID" 2>/dev/null; then
		wait "$APP_PID"
		exit $?
	fi
	attempt=$((attempt + 1))
	if [ "$attempt" -ge 120 ]; then
		echo "Backend chưa mở health endpoint sau 120 giây; dừng container." >&2
		stop_app
		exit 1
	fi
	sleep 1
done

# Migrations đã hoàn tất trước khi health endpoint hoạt động; upgrade chỉ đồng bộ catalog.
# Upgrade lỗi không được kéo sập HTTP server, nhưng luôn hiện trong runtime logs.
(crew upgrade || echo "Crew upgrade failed; backend remains available." >&2) &

wait "$APP_PID"
