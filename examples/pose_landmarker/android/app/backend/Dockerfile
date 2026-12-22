FROM python:3.11-slim-bookworm
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /srv
COPY requirements*.txt ./
RUN python -m pip install --no-cache-dir -r requirements.txt -r requirements-postgres.txt
COPY app ./app
USER 65532:65532
EXPOSE 8000
CMD ["uvicorn","app.main:app","--host","0.0.0.0","--port","8000","--no-access-log"]
