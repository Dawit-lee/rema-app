"""OpenAI 응답 대기를 흉내 내는 HTTP 서버. /?ms=250 이면 250ms 뒤에 응답한다. 동시 요청을 서로 막지 않는다(asyncio)."""
import asyncio
import sys
from urllib.parse import parse_qs, urlparse


async def handle(reader, writer):
    line = (await reader.readline()).decode()
    while (await reader.readline()) not in (b"\r\n", b""):
        pass
    ms = int(parse_qs(urlparse(line.split(" ")[1]).query).get("ms", ["0"])[0])
    await asyncio.sleep(ms / 1000)
    writer.write(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok")
    await writer.drain()
    writer.close()


async def main(port):
    server = await asyncio.start_server(handle, "127.0.0.1", port, backlog=1024)
    async with server:
        await server.serve_forever()


asyncio.run(main(int(sys.argv[1])))
