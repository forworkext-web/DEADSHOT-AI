ARG TOOLCHAIN_IMAGE=ghcr.io/forworkext-web/deadshot-media-worker:toolchain-v1
FROM ${TOOLCHAIN_IMAGE}

WORKDIR /opt/deadshot
COPY app ./app
COPY tests ./tests
RUN useradd --create-home --uid 10001 deadshot && mkdir -p /work/jobs /models && chown -R deadshot:deadshot /work /opt/deadshot /models
USER deadshot
ENV HOME=/home/deadshot DEADSHOT_WORK_ROOT=/work/jobs
# Fail the image build if native OCR, image, speech, Blender or Natron operations are not functional.
RUN python tests/toolchain_ops_smoke.py
EXPOSE 8080
CMD ["uvicorn", "app.api:app", "--host", "0.0.0.0", "--port", "8080"]
