# SmartDesk Pro

DSA-driven IT incident management for a bank. Monitoring alerts and customer tickets flow through a **heap → greedy assignment → per-engineer priority queues → SLA clock → escalation** pipeline, and the Admin portal visualises every algorithm *live* on the real data.

## Run it

# 1. backend  
cd backend
mvn spring-boot:run

# 2. frontend (new terminal)
cd frontend
npm install
npm run dev          # open http://localhost:5173

