FROM python:3.12-slim
WORKDIR /app
COPY pyproject.toml ./
COPY accountant_server ./accountant_server
RUN pip install --no-cache-dir . && useradd -r -u 10001 accountant && mkdir /data && chown accountant /data
USER accountant
ENV ACCOUNTANT_DATA_DIR=/data ACCOUNTANT_HOST=0.0.0.0 ACCOUNTANT_PORT=8765 PYTHONUNBUFFERED=1
VOLUME /data
EXPOSE 8765
HEALTHCHECK --interval=60s --timeout=5s CMD python -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8765/v1/health')"
CMD ["accountant-server", "serve"]
