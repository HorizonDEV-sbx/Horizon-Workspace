# Server di Horizon Account (Horizon Workspace): solo Python, nessuna dipendenza.
FROM python:3.13-alpine
RUN adduser -D -h /data horizon
COPY horizon_account.py /app/horizon_account.py
USER horizon
VOLUME /data
ENV HORIZON_ACCOUNT_DB=/data/horizon-account.db HORIZON_ACCOUNT_PORT=8080
EXPOSE 8080
CMD ["python3", "-u", "/app/horizon_account.py"]
