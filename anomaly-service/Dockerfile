# Build and run through docker-compose.phase8.yml.
#
# The trained models are not in the image or in Git. They are mounted read-only at run time (README, "Docker").
FROM python:3.13.7-slim-trixie

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

# The app looks for models/ and benchmarks/results/ next to its own folder, as in the repository.
WORKDIR /srv/anomaly-service

COPY requirements-service.txt .
RUN pip install -r requirements-service.txt

RUN useradd --create-home --uid 10001 appuser
COPY app ./app
COPY db ./db
USER appuser

EXPOSE 8001

# /health answers only after both models are loaded.
HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8001/health', timeout=4)"]

CMD ["sh", "-c", "python -m app.migrate && exec uvicorn app.main:app --host 0.0.0.0 --port 8001"]
