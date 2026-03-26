FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

COPY requirements-dev.txt requirements.txt ./
RUN pip install --no-cache-dir -r requirements-dev.txt

COPY src ./src

# run in non-root user and add healthcheck, cos this is not a lambda, only prod is lambda so no need
RUN groupadd --system app && useradd --system --gid app --create-home app \
    && chown -R app:app /app

USER app
HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD python -c "import src.sqs_worker" || exit 1

CMD ["python", "-m", "src.sqs_worker"]
