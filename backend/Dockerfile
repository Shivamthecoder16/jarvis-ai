FROM python:3.12-slim

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app

ENV PORT=8080 \
    JARVIS_DB_PATH=/tmp/jarvis.db \
    GEMINI_MODEL=gemini-3.5-flash-lite \
    JARVIS_DAILY_FREE_LIMIT=25 \
    JARVIS_ALLOW_BYOK_HEADER=true

EXPOSE 8080

CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8080}"]
