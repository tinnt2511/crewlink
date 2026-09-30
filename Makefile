.PHONY: help setup up down run test upgrade migrate migrate-create seed reset export export-sql export-docs resolve

# Mặc định hiển thị trợ giúp
help:
	@./crew

# Cài đặt lệnh 'crew' vào PATH để gõ toàn cục
setup:
	@./crew setup

# Quản lý Docker hạ tầng
up:
	@./crew up

down:
	@./crew down

# Khởi chạy ứng dụng Spring Boot & Chạy Test
run:
	@./crew run

test:
	@./crew test

# Database & Migration Flyway
migrate:
	@./crew migrate

migrate-create:
	@./crew migrate:create $(module) $(name)

seed:
	@./crew seed

reset:
	@./crew reset

# Export Module & Tài liệu
export:
	@./crew export $(module) $(out)

export-sql:
	@./crew export-sql $(module) $(out)

export-docs:
	@./crew export-docs

# Maven dependencies
resolve:
	@./crew resolve

# Đồng bộ khai báo permissions/settings của các module
upgrade:
	@./crew upgrade
