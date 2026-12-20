# SPDX-License-Identifier: MIT
# Stream an actual >512 MiB stored resource without a second copy on disk.
import sys,zipfile
with zipfile.ZipFile(sys.stdout.buffer,"w",compression=zipfile.ZIP_STORED) as z:
    with z.open("Payload/Orbit.app/large.dat","w") as out:
        chunk=bytes(1024*1024)
        for _ in range(513):
            out.write(chunk)
    z.write("build/Orbit","Payload/Orbit.app/Orbit")
