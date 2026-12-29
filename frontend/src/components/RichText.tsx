import { Fragment } from 'react';

/**
 * Muestra **negrita**, *cursiva* y títulos ### sin interpretar HTML: los avisos incluyen
 * conceptos bancarios y nombres de adjuntos de correo, que puede escribir cualquiera.
 */
export function RichText({ text }: { text: string }) {
    return (
        <>
            {text.split('\n').map((line, index) => {
                const heading = /^#{1,4}\s+(.*)$/.exec(line);
                const content = inline(heading ? heading[1] : line);
                return (
                    <Fragment key={index}>
                        {index > 0 && '\n'}
                        {heading ? <strong className="text-foreground">{content}</strong> : content}
                    </Fragment>
                );
            })}
        </>
    );
}

function inline(line: string) {
    return line.split(/(\*\*[^*]+\*\*|\*[^*\s][^*]*\*)/g).map((part, index) => {
        if (/^\*\*[^*]+\*\*$/.test(part)) return <strong key={index} className="text-foreground">{part.slice(2, -2)}</strong>;
        if (/^\*[^*]+\*$/.test(part)) return <em key={index}>{part.slice(1, -1)}</em>;
        return part;
    });
}
