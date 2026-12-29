# Python Package Bundling

This directory contains Python wheel (.whl) files that are bundled with the module for offline installation.

## Structure

```
python-packages/
├── windows-x64/          # Windows 64-bit wheels
│   ├── jedi-*.whl
│   ├── requests-*.whl
│   ├── numpy-*.whl
│   └── ...
├── linux-x64/            # Linux 64-bit wheels
│   ├── jedi-*.whl
│   ├── requests-*.whl
│   ├── numpy-*.whl
│   └── ...
├── packages.json         # Package metadata (in parent directory)
├── download_wheels.py    # Helper script to download wheels
└── README.md             # This file
```

## Downloading Wheels

### Option 1: Automated Download (Recommended)

Run the helper script to download all required wheels:

```bash
cd gateway/src/main/resources/python-packages
python3 download_wheels.py
```

This will download all wheels specified in `packages.json` for both Windows and Linux platforms.

The gateway serves `packages.json` as the package catalogue, so its `wheels` name the versions bundled here:
`node --test tests/package-catalog.test.js` fails when they differ.

### Option 2: Manual Download

Download wheels manually from PyPI:

```bash
# Create destination directories
mkdir -p windows-x64 linux-x64

# Download for Windows (example: jedi)
pip download --no-deps --dest windows-x64 --platform win_amd64 --python-version 3.11 --only-binary :all: jedi

# Download for Linux (example: jedi)
pip download --no-deps --dest linux-x64 --platform manylinux2014_x86_64 --python-version 3.11 --only-binary :all: jedi
```

## Package Bundles

The module provides three package bundles:

### 1. **jedi** (4.8MB per platform)
- Intelligent auto-completion for IDE
- Pure Python, works on all platforms
- **Recommended for all users**

Packages:
- jedi
- parso

### 2. **web** (0.6MB per platform)
- HTTP library for web/API calls
- Pure Python except charset-normalizer, which has a compiled wheel for each of the two x86-64 platforms
- **Recommended for users making HTTP requests**

Packages:
- requests
- urllib3
- certifi
- charset-normalizer
- idna

### 3. **datascience** (41.4MB bundled for Windows, 2.4MB for Linux)
- Numerical computing and data analysis
- On Linux only the pure Python wheels are bundled: the compiled ones (numpy, pandas and the rest) come from PyPI
- Platform-specific (contains compiled extensions)
- **For users doing data analysis, plotting**

Packages:
- numpy
- pandas
- matplotlib
- python-dateutil, pytz, six, tzdata
- contourpy, cycler, fonttools, kiwisolver
- packaging, pillow, pyparsing

## Adding New Packages

To add a new package bundle:

1. **Update packages.json** (in parent directory):
```json
{
  "mypackage": {
    "version": "1.0.0",
    "description": "My custom package",
    "wheels": [
      "mypackage-1.0.0-py3-none-any.whl"
    ],
    "pipPackages": [
      "mypackage"
    ],
    "importName": "mypackage",
    "requiredFor": [
      "Custom functionality"
    ]
  }
}
```

2. **Download wheels** for both platforms:
```bash
python3 download_wheels.py
```

3. **Rebuild module** to include the new wheels

## Size Considerations

- **Jedi**: 9.6MB (4.8MB for each of the two platforms)
- **Web tools**: 1.2MB (0.6MB for each)
- **Data Science**: 43.8MB (41.4MB Windows, 2.4MB Linux)

The .modl file size will increase by the total size of bundled wheels. The package catalogue reports each bundle's size for
the gateway's own platform, read from these files.

## Installation in Air-Gapped Environments

Once wheels are bundled:

1. Install module as normal (.modl file contains all wheels)
2. In Gateway config page, select which packages to install
3. Click "Install Selected Packages"
4. Packages install from bundled wheels (no internet required)

The compiled wheels are built for CPython 3.11 on x86-64 Windows and Linux only. Each installed Python is offered the wheels
whose Python, ABI and platform tags it can load (any version takes the pure Python ones) and takes the rest from PyPI, in the
same pip run. When that run goes to PyPI, pip may also take a newer version of a package than the bundled one. A package
already installed is not upgraded. So **these need internet for the bundles with compiled wheels** (web, datascience): any other Python version, a
free-threaded or non-CPython build, any other processor or operating system (ARM, macOS), and data science on Linux, whose
compiled wheels are not bundled. jedi is pure Python and installs anywhere with no internet. `pip check` runs before and
after an install: a conflict that is new fails it, and one that was already there is a warning.

## Verification

After downloading wheels, verify they're correct:

```bash
# List all wheels
find windows-x64 linux-x64 -name "*.whl" | sort

# Check total size
du -sh windows-x64 linux-x64
```

## Notes

- Wheels are platform and Python-version specific
- This module targets Python 3.11
- Pure Python wheels (py3-none-any) work on all platforms
- Platform wheels (cp311-cp311-*) are platform-specific
- Always test package installation after bundling

## Troubleshooting

**Wheel download fails:**
- Check internet connection
- Try downloading manually from https://pypi.org/
- Some packages may not have pre-built wheels for all platforms

**Wrong wheel downloaded:**
- Verify Python version (should be 3.11)
- Check platform tags (win_amd64, manylinux2014_x86_64)
- Manually download correct wheel if needed

**Module size too large:**
- Bundle only essential packages (jedi + web)
- Data science packages are optional
- Users can install packages manually if needed
