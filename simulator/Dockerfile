FROM python:3.12-slim
RUN useradd --system --uid 10001 sim && mkdir /state && chown sim /state
WORKDIR /app
COPY pyproject.toml ./
COPY o2csim ./o2csim
RUN pip install --no-cache-dir .
COPY docker-entrypoint.sh /usr/local/bin/
USER 10001
VOLUME /state
ENTRYPOINT ["docker-entrypoint.sh"]
