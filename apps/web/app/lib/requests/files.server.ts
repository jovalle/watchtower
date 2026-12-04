import { createHash, randomUUID } from "node:crypto";
import { constants } from "node:fs";
import { link, lstat, mkdir, open, realpath, unlink } from "node:fs/promises";
import { dirname, extname, isAbsolute, join, relative, sep } from "node:path";
import { NativeError } from "~/lib/native/http.server";

export function within(root: string, path: string): boolean {
  const value = relative(root, path);
  return !isAbsolute(value) && value !== ".." && !value.startsWith(`..${sep}`);
}

export async function directory(path: string): Promise<string> {
  try {
    const canonical = await realpath(path);
    if ((await lstat(canonical)).isDirectory()) return canonical;
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code !== "ENOENT") throw error;
  }
  throw new NativeError(409, "conflict", "An import directory is missing or unavailable.");
}

export function sourceSegments(source: string): string[] {
  const segments = source.split("/");
  if (source.length > 1024 || isAbsolute(source) || /[\\\p{Cc}]/u.test(source)
    || segments.some((segment) => !segment || segment === "." || segment === "..")
    || ![".mkv", ".webm", ".mp4", ".m4v"].includes(extname(source).toLowerCase())) {
    throw new NativeError(400, "invalid_request", "Choose a relative staging path to an MKV, WebM, or MP4 video.");
  }
  return segments;
}

async function openRegular(path: string) {
  if (await realpath(path) !== path) throw new NativeError(400, "invalid_request", "Import paths cannot contain symbolic links.");
  const handle = await open(path, constants.O_RDONLY | constants.O_NOFOLLOW | constants.O_NONBLOCK);
  if ((await handle.stat()).isFile()) return handle;
  await handle.close();
  throw new NativeError(400, "invalid_request", "The import path must point to a regular file.");
}

async function checksum(handle: Awaited<ReturnType<typeof openRegular>>) {
  const first = await handle.stat();
  const hash = createHash("sha256");
  let size = 0;
  for await (const chunk of handle.createReadStream({ start: 0, autoClose: false })) {
    size += chunk.length;
    hash.update(chunk);
  }
  const last = await handle.stat();
  if (size !== first.size || size !== last.size || first.mtimeMs !== last.mtimeMs || first.ctimeMs !== last.ctimeMs) {
    throw new NativeError(409, "conflict", "The staged file changed while it was being read.");
  }
  return { size, digest: hash.digest("hex") };
}

export async function fingerprint(source: string) {
  const handle = await openRegular(source);
  try {
    const header = Buffer.alloc(8);
    const { bytesRead } = await handle.read(header, 0, header.length, 0);
    const extension = extname(source).toLowerCase();
    const matroska = extension === ".mkv" || extension === ".webm";
    const valid = matroska ? header.readUInt32BE(0) === 0x1a45dfa3 : header.toString("ascii", 4, 8) === "ftyp";
    if (bytesRead < 8 || !valid) throw new NativeError(400, "invalid_request", "The staged file header does not match its video extension.");
    return await checksum(handle);
  } finally {
    await handle.close();
  }
}

export async function diskFingerprint(path: string) {
  let handle;
  try { handle = await openRegular(path); }
  catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return null;
    throw error;
  }
  try { return await checksum(handle); }
  finally { await handle.close(); }
}

export async function syncDirectory(path: string) {
  const handle = await open(path, constants.O_RDONLY);
  try { await handle.sync(); }
  catch (error) {
    if (!["EINVAL", "EPERM", "ENOTSUP", "EOPNOTSUPP"].includes((error as NodeJS.ErrnoException).code ?? "")) throw error;
  } finally { await handle.close(); }
}

export async function matchingFile(path: string, expected: { size: number; digest: string }): Promise<boolean> {
  let handle;
  try {
    handle = await openRegular(path);
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return false;
    throw error;
  }
  try {
    const stats = await handle.stat();
    if (stats.size === expected.size && (await checksum(handle)).digest === expected.digest) return true;
    throw new NativeError(409, "conflict", "The library destination is occupied by a different file.");
  } finally {
    await handle.close();
  }
}

export async function publishFile(
  source: string, target: string, root: string, expected: { size: number; digest: string }, recheck: () => void,
) {
  // Each directory is verified before the next component is created.
  let directory = root;
  for (const component of relative(root, dirname(target)).split(sep).filter(Boolean)) {
    directory = join(directory, component);
    await mkdir(directory).catch((error: NodeJS.ErrnoException) => { if (error.code !== "EEXIST") throw error; });
    if ((await lstat(directory)).isSymbolicLink() || await realpath(directory) !== directory) {
      throw new NativeError(409, "conflict", "The library directory contains a symbolic link.");
    }
  }
  if (await matchingFile(target, expected)) return;
  const handle = await openRegular(source);
  try {
    if ((await checksum(handle)).digest !== expected.digest) {
      throw new NativeError(409, "conflict", "The staged file changed since the import was approved.");
    }
    const input = await handle.stat();
    const live = await lstat(source);
    if (!live.isFile() || input.ino !== live.ino || input.dev !== live.dev || input.size !== live.size || input.mtimeMs !== live.mtimeMs) {
      throw new NativeError(409, "conflict", "The approved staged file was replaced.");
    }
    recheck();
    try {
      await link(source, target);
      const output = await lstat(target);
      if (!output.isFile() || output.ino !== input.ino || output.dev !== input.dev) {
        throw new NativeError(409, "conflict", "The staged file changed before it could be linked.");
      }
    } catch (error) {
      const code = (error as NodeJS.ErrnoException).code;
      if (code === "EEXIST" && await matchingFile(target, expected)) return;
      if (code !== "EXDEV" && code !== "EPERM" && code !== "ENOTSUP" && code !== "EOPNOTSUPP" && code !== "EMLINK") throw error;
      const temporary = join(dirname(target), `.watchtower-${randomUUID()}.part`);
      const output = await open(temporary, "wx");
      try {
        try {
          for await (const chunk of handle.createReadStream({ start: 0, autoClose: false })) {
            await output.writeFile(chunk);
          }
          await output.sync();
        } finally {
          await output.close();
        }
        await matchingFile(temporary, expected);
        recheck();
        await link(temporary, target).catch(async (error: NodeJS.ErrnoException) => {
          if (error.code !== "EEXIST" || !await matchingFile(target, expected)) throw error;
        });
      } finally {
        await unlink(temporary);
      }
    }
    // Sync the directory entry so a successful publication can be recovered after restart.
    await syncDirectory(dirname(target));
  } finally {
    await handle.close();
  }
}
