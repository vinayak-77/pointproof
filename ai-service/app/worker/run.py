"""Starts the queue worker: uv run python -m app.worker.run"""

import asyncio
import logging
import signal

from redis.asyncio import Redis

from app.core_client import CoreClient
from app.object_store import S3ObjectStore
from app.settings import get_settings
from app.worker.consumer import Consumer
from app.worker.handlers import build_handlers


async def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    settings = get_settings()
    redis = Redis.from_url(settings.redis_url)
    core = CoreClient(settings.core_api_url, settings.service_token)
    store = S3ObjectStore(
        settings.object_store_url,
        settings.rustfs_access_key,
        settings.rustfs_secret_key,
        settings.bucket,
    )
    await store.ensure_bucket()

    from app.pipeline import build_pipeline_handlers

    handlers = build_handlers(**build_pipeline_handlers(settings, core, store, redis))
    consumer = Consumer(redis, core, handlers, consumer=settings.worker_name)

    stop = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGINT, signal.SIGTERM):
        loop.add_signal_handler(sig, stop.set)
    try:
        await consumer.run_forever(stop)
    finally:
        await core.aclose()
        await redis.aclose()


if __name__ == "__main__":
    asyncio.run(main())
