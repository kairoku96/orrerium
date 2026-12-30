"""range_server.py <port> <folder>: a web server that can send parts of a file, as GitHub's does (python -m http.server can't)."""
import functools, http.server, os, re, sys

class Handler(http.server.SimpleHTTPRequestHandler):
    def do_GET(self):
        path = self.translate_path(self.path)
        m = re.fullmatch(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if not m or not os.path.isfile(path): return super().do_GET()
        size = os.path.getsize(path)
        a, b = m.groups()
        if not a: return self.send_error(501, "Unsupported client range")      # "the last b bytes": GitHub's says this
        start = int(a)
        end = min(size, int(b) + 1) if b else size
        if start >= end: return self.send_error(416)
        self.send_response(206)
        self.send_header("Content-Range", f"bytes {start}-{end - 1}/{size}")
        self.send_header("Content-Length", str(end - start))
        self.end_headers()
        with open(path, "rb") as f:
            f.seek(start)
            while start < end:
                block = f.read(min(1 << 16, end - start))
                self.wfile.write(block)
                start += len(block)

handler = functools.partial(Handler, directory=sys.argv[2])
http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), handler).serve_forever()
