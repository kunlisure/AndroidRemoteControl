package com.remote.server;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

/**
 * HTTP 文件服务器（默认 9091）：
 * GET  /list?path=        目录列表(JSON)
 * GET  /download?path=    下载文件
 * POST /upload?path=dir&name=xxx   上传文件(multipart)
 * 支持 CORS，供网页端跨域访问。
 */
public class FileServer extends NanoHTTPD {

    private final FileManager fm;

    FileServer(int port, FileManager fm) {
        super(port);
        this.fm = fm;
    }

    @Override
    public Response serve(IHTTPSession session) {
        Method method = session.getMethod();
        String uri = session.getUri();

        if (method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(""));
        }

        try {
            if ("/".equals(uri) && method == Method.GET) {
                Response r = newFixedLengthResponse("{\"status\":\"ok\",\"service\":\"AndroidRemoteControl\"}");
                r.setMimeType("application/json");
                return withCors(r);
            }
            if ("/list".equals(uri) && method == Method.GET) {
                return withCors(jsonList(getParam(session, "path", "/sdcard")));
            }
            if ("/download".equals(uri) && method == Method.GET) {
                return withCors(download(getParam(session, "path", "")));
            }
            if ("/upload".equals(uri) && method == Method.POST) {
                return withCors(upload(session, getParam(session, "path", "/sdcard"),
                        getParam(session, "name", "")));
            }
            Response r = newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found");
            return withCors(r);
        } catch (Exception e) {
            AppLog.log("HTTP错误：" + e.getMessage());
            Response r = newFixedLengthResponse("error: " + e.getMessage());
            r.setStatus(Response.Status.INTERNAL_ERROR);
            return withCors(r);
        }
    }

    private Response jsonList(String path) {
        StringBuilder sb = new StringBuilder("{\"path\":")
                .append(JSONObject.quote(path)).append(",\"files\":[");
        boolean first = true;
        for (FileManager.Entry e : fm.list(path)) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(JSONObject.quote(e.name))
                    .append(",\"dir\":").append(e.dir)
                    .append(",\"size\":").append(e.size).append('}');
        }
        sb.append("]}");
        Response r = newFixedLengthResponse(sb.toString());
        r.setMimeType("application/json");
        return r;
    }

    private Response download(String path) throws Exception {
        File f = new File(path);
        if (!f.exists() || !f.isFile()) {
            Response r = newFixedLengthResponse("not found");
            r.setStatus(Response.Status.NOT_FOUND);
            return r;
        }
        FileInputStream fis = new FileInputStream(f);
        Response r = newFixedLengthResponse(Response.Status.OK,
                "application/octet-stream", fis, f.length());
        return r;
    }

    private Response upload(IHTTPSession session, String dir, String name) throws Exception {
        Map<String, String> files = new HashMap<>();
        session.parseBody(files);
        File destDir = new File(dir);
        File saved = null;
        for (Map.Entry<String, String> e : files.entrySet()) {
            File src = new File(e.getValue());
            if (src.exists() && src.isFile()) {
                String fn = (name == null || name.isEmpty()) ? src.getName() : name;
                File dest = new File(destDir, fn);
                copy(src, dest);
                saved = dest;
                break;
            }
        }
        if (saved == null) {
            Response r = newFixedLengthResponse("{\"ok\":false}");
            r.setMimeType("application/json");
            return r;
        }
        AppLog.log("文件已上传：" + saved.getAbsolutePath());
        Response r = newFixedLengthResponse("{\"ok\":true,\"path\":" +
                JSONObject.quote(saved.getAbsolutePath()) + "}");
        r.setMimeType("application/json");
        return r;
    }

    private void copy(File src, File dest) throws Exception {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private String getParam(IHTTPSession s, String key, String def) {
        Map<String, List<String>> p = s.getParameters();
        if (p.containsKey(key)) {
            List<String> v = p.get(key);
            if (v != null && !v.isEmpty()) return v.get(0);
        }
        return def;
    }

    private Response withCors(Response r) {
        r.addHeader("Access-Control-Allow-Origin", "*");
        r.addHeader("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
        r.addHeader("Access-Control-Allow-Headers", "*");
        return r;
    }
}
