.PHONY: run dev down backend-up frontend-install frontend-dev check

run:
	cd backend && docker compose up --build -d
	@echo "DevForge is starting on http://localhost:3000"

dev: backend-up frontend-install
	cd frontend && npm run dev

down:
	cd backend && docker compose down

backend-up:
	cd backend && docker compose up --build -d --scale frontend=0

frontend-install:
	cd frontend && npm install

frontend-dev:
	cd frontend && npm run dev

check:
	cd backend/provisioner && go test ./...
	cd frontend && npm run lint && npm run build
