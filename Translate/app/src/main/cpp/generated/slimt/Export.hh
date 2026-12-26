
#ifndef SLIMT_EXPORT_H
#define SLIMT_EXPORT_H

#ifdef SLIMT_STATIC_DEFINE
#  define SLIMT_EXPORT
#  define SLIMT_NO_EXPORT
#else
#  ifndef SLIMT_EXPORT
#    ifdef slimt_EXPORTS
        /* We are building this library */
#      define SLIMT_EXPORT 
#    else
        /* We are using this library */
#      define SLIMT_EXPORT 
#    endif
#  endif

#  ifndef SLIMT_NO_EXPORT
#    define SLIMT_NO_EXPORT 
#  endif
#endif

#ifndef SLIMT_DEPRECATED
#  define SLIMT_DEPRECATED __attribute__ ((__deprecated__))
#endif

#ifndef SLIMT_DEPRECATED_EXPORT
#  define SLIMT_DEPRECATED_EXPORT SLIMT_EXPORT SLIMT_DEPRECATED
#endif

#ifndef SLIMT_DEPRECATED_NO_EXPORT
#  define SLIMT_DEPRECATED_NO_EXPORT SLIMT_NO_EXPORT SLIMT_DEPRECATED
#endif

#if 0 /* DEFINE_NO_DEPRECATED */
#  ifndef SLIMT_NO_DEPRECATED
#    define SLIMT_NO_DEPRECATED
#  endif
#endif

#endif /* SLIMT_EXPORT_H */
