#!/usr/bin/env python3
"""Verify the APK's signature and compare its public signer certificate with the supplied PEM."""
import argparse
import hashlib
import re
import ssl
import subprocess
from pathlib import Path

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('apk', type=Path)
    parser.add_argument('certificate', type=Path)
    parser.add_argument('apksigner', type=Path)
    args = parser.parse_args()
    expected = hashlib.sha256(ssl.PEM_cert_to_DER_cert(args.certificate.read_text())).hexdigest()
    result = subprocess.run([str(args.apksigner), 'verify', '--verbose', '--print-certs',
                             '--min-sdk-version', '28', str(args.apk)], text=True, capture_output=True)
    if result.returncode:
        raise SystemExit('APK signature verification failed: '+result.stderr.strip())
    actual = re.findall(r'Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)', result.stdout)
    if len(actual) != 1 or actual[0].lower() != expected:
        raise SystemExit('APK signer certificate does not match the expected platform certificate.')
    print('APK signature verified; signer matches the platform certificate.')

if __name__ == '__main__':
    main()
