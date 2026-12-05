FROM python:3.15.2-slim
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 WELLNESS_MODE=live
WORKDIR /app
COPY requirements*.txt constraints.txt ./
ARG REQUIREMENTS=requirements.txt
RUN pip install --no-cache-dir -r "$REQUIREMENTS" && pip check
COPY *.py ./
COPY multi_tool_agent/*.py ./multi_tool_agent/
COPY prompts/ ./prompts/
COPY live_audio/ ./live_audio/
RUN chmod -R u=rwX,go=rX /app
USER 65532:65532
EXPOSE 8080
CMD ["sh", "-c", "exec python -m uvicorn server:app --host 0.0.0.0 --ws-max-size 262144 --port ${PORT:-8080}"]
