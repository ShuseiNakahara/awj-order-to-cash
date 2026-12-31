FROM ghcr.io/astral-sh/uv:0.14.0 AS uv

FROM python:3.15-slim
RUN useradd --system --uid 10001 sim && mkdir /state && chown sim /state
WORKDIR /app
COPY pyproject.toml uv.lock ./
COPY o2csim ./o2csim
RUN --mount=from=uv,source=/uv,target=/usr/local/bin/uv \
  uv sync --locked --no-dev --no-editable --no-cache --compile-bytecode
ENV PATH="/app/.venv/bin:$PATH"
COPY docker-entrypoint.sh /usr/local/bin/
USER 10001
VOLUME /state
ENTRYPOINT ["docker-entrypoint.sh"]
